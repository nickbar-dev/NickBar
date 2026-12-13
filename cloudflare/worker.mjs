const PERIOD_SECONDS = new Map([
    ["24h", 86_400],
    ["7", 7 * 86_400],
    ["30", 30 * 86_400],
]);

const RANKING_QUERY = `
    SELECT MIN(title) AS title, MIN(artist) AS artist, COUNT(*) AS plays,
        CASE WHEN COUNT(DISTINCT LOWER(album)) = 1 THEN MIN(album) END AS album
    FROM play_events
    WHERE played_at > ?1 AND played_at <= ?2
    GROUP BY track_key
    ORDER BY plays DESC, track_key ASC
    LIMIT 50
`;

function json(data, status = 200, headers = {}) {
    return Response.json(data, {
        status,
        headers: {
            "Access-Control-Allow-Origin": "*",
            "Cache-Control": "no-store",
            ...headers,
        },
    });
}

export default {
    async fetch(request, env) {
        const url = new URL(request.url);
        if (url.pathname === "/api/plays" || url.pathname === "/api/account") {
            try {
                return await handlePrivateRoute(request, env, url.pathname);
            } catch (error) {
                console.error("Falha interna nas rotas do ranking", error.name);
                return json({ error: "service_unavailable" }, 503);
            }
        }
        if (url.pathname === "/api/ranking/cover") {
            try {
                return await rankingCover(request, env.DB, url);
            } catch (error) {
                console.error("Falha ao consultar capa do ranking", error.name);
                return json({ error: "cover_unavailable" }, 503);
            }
        }
        if (url.pathname !== "/api/ranking") return json({ error: "not_found" }, 404);
        if (request.method !== "GET") {
            return json({ error: "method_not_allowed" }, 405, { Allow: "GET" });
        }

        const period = url.searchParams.get("period") ?? "30";
        const seconds = PERIOD_SECONDS.get(period);
        if (!seconds) return json({ error: "invalid_period" }, 400);

        try {
            const now = Math.floor(Date.now() / 1000);
            const { results } = await env.DB.prepare(RANKING_QUERY).bind(now - seconds, now).all();
            const tracks = results.map(track => {
                const correction = catalogCorrection(track);
                return correction ? { ...track, displayTitle: correction.title, displayArtist: correction.artist } : track;
            });
            return json({ period, tracks }, 200, { "Cache-Control": "public, max-age=60" });
        } catch (error) {
            console.error("Falha na consulta do ranking", error);
            return json({ error: "ranking_unavailable" }, 503);
        }
    },
};

const INSERT_PLAY = `
    INSERT INTO play_events (event_id, account_id, track_key, title, artist, played_at, album)
    SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7
    WHERE NOT EXISTS (
        SELECT 1 FROM ranking_deleted_accounts WHERE account_id = ?2
    ) AND NOT EXISTS (
        SELECT 1 FROM play_events WHERE account_id = ?2 AND played_at > ?6 - 15
    )
    ON CONFLICT(event_id) DO NOTHING
`;

async function handlePrivateRoute(request, env, path) {
    const allowed = path === "/api/plays" ? ["POST"] : ["GET", "DELETE"];
    if (!allowed.includes(request.method)) {
        return json({ error: "method_not_allowed" }, 405, { Allow: allowed.join(", ") });
    }
    if (!env.SUPABASE_URL || !env.SUPABASE_PUBLISHABLE_KEY) {
        return json({ error: "auth_not_configured" }, 503);
    }

    const authorization = request.headers.get("authorization");
    if (!authorization?.startsWith("Bearer ")) return json({ error: "sign_in_required" }, 401);

    let authUrl;
    try {
        authUrl = new URL("/auth/v1/user", env.SUPABASE_URL);
        if (authUrl.protocol !== "https:" || authUrl.username || authUrl.password) {
            return json({ error: "auth_not_configured" }, 503);
        }
    } catch {
        return json({ error: "auth_not_configured" }, 503);
    }
    let verified;
    try {
        verified = await fetch(authUrl, {
            headers: { apikey: env.SUPABASE_PUBLISHABLE_KEY, Authorization: authorization },
            // Keep the authorization headers on this request only, including on older Worker runtimes.
            redirect: "manual",
            signal: AbortSignal.timeout(5000),
        });
    } catch (error) {
        console.error("Falha ao consultar a sessão no Supabase", error.name);
        return json({ error: "auth_unavailable" }, 503);
    }
    if (verified.status === 401 || verified.status === 403) {
        return json({ error: "invalid_session" }, 401);
    }
    if (!verified.ok) {
        console.error("Resposta inesperada do Supabase ao consultar a sessão", verified.status);
        return json({ error: "auth_unavailable" }, 503);
    }

    const user = await verified.json();
    const discordIdentity = Array.isArray(user.identities) &&
        user.identities.some(identity => identity?.provider === "discord");
    if (typeof user.id !== "string" ||
        !/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i.test(user.id) ||
        user.is_anonymous || !discordIdentity) {
        return json({ error: "discord_account_required" }, 403);
    }
    const betaEmail = env.RANKING_BETA_EMAIL?.trim().toLowerCase();
    if (betaEmail && (!user.email_confirmed_at || user.email?.toLowerCase() !== betaEmail)) {
        return json({ error: "beta_access_denied" }, 403);
    }

    const accountId = user.id;
    if (path === "/api/account") {
        if (request.method === "DELETE") return deleteAccount(env, authUrl, accountId);
        try {
            const deleting = await env.DB.prepare(
                "SELECT 1 FROM ranking_deleted_accounts WHERE account_id = ?1",
            ).bind(accountId).first();
            return json({ ok: true, deletionPending: Boolean(deleting) });
        } catch (error) {
            console.error("Falha ao consultar a tabela de contas do ranking no D1", error.name);
            return json({ error: "ranking_storage_unavailable" }, 503);
        }
    }

    const play = await readPlay(request);
    if (!play) return json({ error: "invalid_play" }, 400);
    const { eventId, title, artist, album } = play;
    const trackKey = JSON.stringify([normalize(title), normalize(artist)]);
    const now = Math.floor(Date.now() / 1000);
    const result = await env.DB.prepare(INSERT_PLAY)
        .bind(eventId, accountId, trackKey, title, artist, now, album).run();
    return json({ recorded: result.meta.changes === 1 });
}

function normalize(value) {
    return value.normalize("NFKC").replace(/\s+/g, " ").toLowerCase();
}

async function readPlay(request) {
    if (!request.headers.get("content-type")?.toLowerCase().startsWith("application/json")) return null;
    const reader = request.body?.getReader();
    if (!reader) return null;
    const decoder = new TextDecoder("utf-8", { fatal: true });
    let size = 0;
    let raw = "";
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) break;
            size += value.byteLength;
            if (size > 4096) return null;
            raw += decoder.decode(value, { stream: true });
        }
        const data = JSON.parse(raw + decoder.decode());
        if (!data || typeof data !== "object") return null;
        const { eventId } = data;
        const title = cleanLabel(data.title);
        const artist = cleanLabel(data.artist);
        if (typeof eventId !== "string" ||
            !/^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/i.test(eventId) ||
            !title || !artist) return null;
        return { eventId, title, artist, album: cleanLabel(data.album) };
    } catch {
        return null;
    } finally {
        reader.cancel().catch(() => {});
    }
}

function cleanLabel(value) {
    if (typeof value !== "string" || /[\x00-\x1f\x7f]/.test(value)) return null;
    const label = value.normalize("NFKC").trim().replace(/\s+/g, " ");
    return label.length > 0 && label.length <= 160 ? label : null;
}

async function deleteAccount(env, authUrl, accountId) {
    const key = env.SUPABASE_SERVICE_ROLE_KEY;
    if (!key) return json({ error: "deletion_unavailable" }, 503);

    // A reserva e a exclusão do histórico são atômicas, inclusive com envios simultâneos.
    await env.DB.batch([
        env.DB.prepare("INSERT OR IGNORE INTO ranking_deleted_accounts VALUES (?1)").bind(accountId),
        env.DB.prepare("DELETE FROM play_events WHERE account_id = ?1").bind(accountId),
    ]);
    const result = await fetch(new URL("/auth/v1/admin/users/" + accountId, authUrl), {
        method: "DELETE",
        headers: { apikey: key, Authorization: "Bearer " + key },
        redirect: "manual",
        signal: AbortSignal.timeout(5000),
    });
    if (!result.ok && result.status !== 404) return json({ error: "deletion_pending" }, 503);
    return json({ deleted: true });
}

const CATALOG_CORRECTIONS = new Map([
    // https://linkco.re/Qqn84APv?lang=en
    [JSON.stringify(["trickstarz", "trickstarz"]), {
        title: "Trickstarz", artist: "Yu_Asahina",
    }],
    // https://www.sonymusic.co.jp/artist/yamazaru/discography/ESCL-4464
    [JSON.stringify(["風 (kaze)", "naruto shippuden op"]), {
        title: "風 (Kaze)", artist: "Yamazaru (山猿)", searchTitle: "風", searchArtist: "山猿",
    }],
]);

function catalogCorrection(track) {
    return CATALOG_CORRECTIONS.get(JSON.stringify([normalize(track.title), normalize(track.artist)]));
}

const MBID = /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/i;
const COVER_INTERVAL = 1100;
const COVER_AGENT = "NickBarRanking/1.0 ( https://github.com/nickbar-dev/NickBar/issues )";

function catalogText(value) {
    return typeof value === "string"
        ? value.normalize("NFKD").toLowerCase().replace(/∞/g, " infinity ").replace(/\p{M}/gu, "")
            .replace(/[^\p{L}\p{N}]+/gu, " ").trim()
        : "";
}

// MusicBrainz release IDs verified against track lists, including translated titles.
const COVER_RELEASES = new Map([
    ["dilemma|nelly feat kelly rowland", [
        { type: "release", id: "ec0220b5-97b2-4474-906d-e85201b39a54", title: "Dilemma" },
        { type: "release", id: "8592ad4c-3ab1-4dca-8d68-5afdc6c67b6a", title: "Nellyville" },
    ]],
    ["endless night|3l", [
        { type: "release", id: "f97ecf04-5bd1-45de-bb55-7e6d4f4a4fdf", title: "TOHO EURO FLASH Vol.2" },
    ]],
    ["ao no sumika|tatsuya kitani", [
        { type: "release", id: "fc155f19-d19a-4339-ae03-a7a3c7704314", title: "Ao no Sumika", aliases: ["青のすみか"] },
    ]],
    ["ao infinity|seiryu", [
        { type: "release", id: "f8a2d57d-a3b7-4573-973d-77fe96aadb63", title: "AO-∞", aliases: ["AO-INFINITY"] },
    ]],
    ["a8c32j4hnvu8ewhdza 8ahc9wjancwj|seedbean", [
        { type: "bandcamp", id: "1656104665", title: "Spectrum", source: "https://seedbean.bandcamp.com/album/spectrum" },
    ]],
    ["automatic|half alive", [
        { type: "release-group", id: "f347d24c-e5e8-46b6-acb5-947e04d8903f", title: "Persona" },
    ]],
]);

function artistCreditText(value) {
    return catalogText(value).replace(/\b(?:featuring|ft)\b/g, "feat");
}

function reviewedCovers(track) {
    const key = catalogText(track.title) + "|" + artistCreditText(track.artist);
    const releases = COVER_RELEASES.get(key) ?? [];
    const album = catalogText(track.album);
    return releases.filter(release => !album ||
        [release.title, ...(release.aliases ?? [])].some(title => catalogText(title) === album))
        .map(({ aliases, ...candidate }) => candidate);
}

function catalogCovers(data, track) {
    const targetTitle = catalogText(track.title);
    const targetArtist = artistCreditText(track.artist);
    const targetAlbum = catalogText(track.album);
    const choices = new Map();
    const recordingsWithReleases = new Set();
    if (!targetTitle || !targetArtist) return [];
    for (const recording of data.recordings ?? []) {
        const credit = recording["artist-credit"] ?? [];
        const artists = [false, true].map(canonical => credit.map(entry => {
            const name = canonical ? entry.artist?.name ?? entry.name : entry.name ?? entry.artist?.name;
            return (name ?? "") + (entry.joinphrase ?? "");
        }).join(""));
        if (catalogText(recording.title) !== targetTitle ||
            !artists.some(artist => artistCreditText(artist) === targetArtist)) continue;
        for (const release of recording.releases ?? []) {
            const group = release["release-group"];
            if (targetAlbum && ![release.title, group?.title].some(title => catalogText(title) === targetAlbum)) continue;
            if (release.status && release.status !== "Official") continue;
            const useGroup = MBID.test(group?.id);
            const id = useGroup ? group.id : release.id;
            if (!MBID.test(id)) continue;
            const type = useGroup ? "release-group" : "release";
            const kind = group?.["primary-type"];
            const preferred = !group?.["secondary-types"]?.length && (kind === "Album" || kind === "Single");
            const title = group?.title ?? release.title;
            if (typeof title !== "string" || !title.trim()) continue;
            if (!MBID.test(recording.id)) continue;
            recordingsWithReleases.add(recording.id);
            const key = type + "/" + id;
            if (!choices.has(key)) choices.set(key, { type, id, title, preferred, date: release.date || "9999" });
        }
    }
    if (recordingsWithReleases.size > 1 && (!targetAlbum || choices.size > 1)) return [];
    return Array.from(choices.values())
        .sort((a, b) => Number(b.preferred) - Number(a.preferred) || a.date.localeCompare(b.date))
        .slice(0, 3)
        .map(({ type, id, title }) => ({ type, id, title }));
}

// Use a new cache key when matching rules or a reviewed credit change.
async function lookupCover(db, track) {
    const trackKey = JSON.stringify(["catalog-v3", catalogText(track.title), artistCreditText(track.artist), catalogText(track.album)]);
    const prior = await db.prepare(
        "SELECT candidates FROM ranking_cover_cache WHERE track_key = ?1 AND expires_at > ?2",
    ).bind(trackKey, Date.now()).first();
    if (prior) return JSON.parse(prior.candidates);

    // A reserva no D1 aplica o intervalo também quando o Worker roda em regiões diferentes.
    const claimSlot = () => db.prepare(
        "UPDATE ranking_cover_lookup_limit SET next_lookup_at = ?1 + ?2 WHERE id = 1 AND next_lookup_at <= ?1 RETURNING id",
    ).bind(Date.now(), COVER_INTERVAL).first();
    let slot = await claimSlot();
    if (!slot) {
        const delay = await db.prepare(
            "SELECT next_lookup_at FROM ranking_cover_lookup_limit WHERE id = 1",
        ).first();
        const wait = (delay?.next_lookup_at ?? 0) - Date.now();
        if (wait > COVER_INTERVAL) return null;
        if (wait > 0) await new Promise(resolve => setTimeout(resolve, wait));
        slot = await claimSlot();
    }
    if (!slot) return null;

    const quote = value => '"' + value.replace(/["\\]/g, "\\$&") + '"';
    const url = new URL("https://musicbrainz.org/ws/2/recording");
    const leadArtist = track.artist.split(/\s+(?:featuring|feat\.?|ft\.?)\s+/i)[0];
    const query = [
        "recording:" + quote(track.title),
        "artistname:" + quote(leadArtist),
        ...(track.album ? ["release:" + quote(track.album)] : []),
    ].join(" AND ");
    url.search = new URLSearchParams({ query, fmt: "json", limit: "20" });
    const response = await fetch(url.href, {
        headers: { "User-Agent": COVER_AGENT, "Accept": "application/json" },
        redirect: "manual",
        signal: AbortSignal.timeout(4500),
    });
    if (response.status === 429 || response.status === 503) {
        const retry = Number(response.headers.get("Retry-After"));
        const backoffMs = (retry > 0 ? retry : 30) * 1000;
        await db.prepare(
            "UPDATE ranking_cover_lookup_limit SET next_lookup_at = MAX(next_lookup_at, ?1) WHERE id = 1",
        ).bind(Date.now() + backoffMs).run();
    }
    if (!response.ok) return null;
    const choices = catalogCovers(await response.json(), track);
    const ttl = choices.length ? 7 * 86_400_000 : 86_400_000;
    await db.prepare(
        "INSERT OR REPLACE INTO ranking_cover_cache (track_key, candidates, expires_at) VALUES (?1, ?2, ?3)",
    ).bind(trackKey, JSON.stringify(choices), Date.now() + ttl).run();
    return choices;
}

async function rankingCover(request, db, url) {
    if (request.method !== "GET") {
        return json({ error: "method_not_allowed" }, 405, { Allow: "GET" });
    }
    const title = url.searchParams.get("title")?.trim();
    const artist = url.searchParams.get("artist")?.trim();
    if (!title || !artist || title.length > 160 || artist.length > 160) {
        return json({ error: "invalid_track" }, 400);
    }

    const now = Math.floor(Date.now() / 1000);
    const { results } = await db.prepare(RANKING_QUERY).bind(now - PERIOD_SECONDS.get("30"), now).all();
    const track = results.find(item => item.title === title && item.artist === artist);
    if (!track) return json({ error: "track_not_found" }, 404);

    const reviewed = reviewedCovers(track);
    if (reviewed.length) {
        return json({ candidates: reviewed }, 200, { "Cache-Control": "public, max-age=300" });
    }
    const correction = catalogCorrection(track);
    const candidates = await lookupCover(db, {
        title: correction?.searchTitle ?? correction?.title ?? track.title,
        artist: correction?.searchArtist ?? correction?.artist ?? track.artist,
        album: track.album,
    });
    if (!candidates) return json({ error: "cover_pending" }, 503, { "Retry-After": "2" });
    return json({ candidates }, 200, { "Cache-Control": "public, max-age=300" });
}