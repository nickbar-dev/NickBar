const DAY_MS = 86_400_000;
const MAX_BODY_BYTES = 1_820_000;
const MAX_AUDIO_LENGTH = 1_080_000;
const ACTIVE_STORY_LIMIT = 5;
const MAX_IMAGE_LENGTH = 175_000;
const COMMUNITY_ACTIVE_LIMIT = 30;
const REPORT_REASONS = new Set(["harmful", "harassment", "spam", "privacy", "other"]);
const STORY_FIELDS = "id, published_at, expires_at, audio_title, audio_artist, audio_duration, avatar_url, author_name, author_discord_id, json_array_length(cards) AS card_count";

function communityMode(env) {
    const mode = env.STORIES_COMMUNITY_MODE;
    return mode === "open" || mode === "invited" ? mode : "off";
}

function canJoinCommunity(env, discord) {
    const mode = communityMode(env);
    return mode === "open" || (mode === "invited" && (env.STORIES_COMMUNITY_INVITES ?? "")
        .split(",").some(id => id.trim() === discord));
}

function ownerAccount(env, account) {
    const owner = env.STORIES_ADMIN_USER_ID?.trim().toLowerCase();
    const discord = env.STORIES_ADMIN_DISCORD_ID?.trim();
    return account.userId === owner && account.discord === discord;
}

const headers = {
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
};

function json(value, status = 200) {
    return Response.json(value, { status, headers });
}

function adminResult(status, reason, upstreamStatus) {
    const details = { status, reason };
    if (upstreamStatus != null) details.upstreamStatus = upstreamStatus;
    console.log("Stories admin", details);
    return { status };
}

async function authenticatedDiscord(request, env) {
    const authorization = request.headers.get("Authorization");
    if (!authorization?.startsWith("Bearer ") || !authorization.slice(7).trim()) {
        return adminResult(401, "missing_session");
    }

    const apiKey = env.SUPABASE_PUBLISHABLE_KEY?.trim();
    if (!/^sb_publishable_[A-Za-z0-9_-]+$/.test(apiKey ?? "")) {
        return adminResult(503, "invalid_supabase_key");
    }

    let origin;
    try {
        origin = new URL(env.SUPABASE_URL?.trim());
    } catch {
        return adminResult(503, "invalid_supabase_url");
    }
    if (origin.protocol !== "https:" || origin.username || origin.password ||
        origin.pathname !== "/" || origin.search || origin.hash) {
        return adminResult(503, "invalid_supabase_url");
    }

    const url = new URL("/auth/v1/user", origin);
    let response;
    try {
        response = await fetch(url, {
            headers: { Authorization: authorization, apikey: apiKey },
            redirect: "manual",
            signal: AbortSignal.timeout(5000),
        });
    } catch (error) {
        return adminResult(503, error.name === "TimeoutError" ? "supabase_timeout" : "supabase_fetch_failed");
    }
    if (response.status === 401 || response.status === 403) {
        return adminResult(401, "supabase_rejected_session_or_key", response.status);
    }
    if (!response.ok) return adminResult(503, "supabase_http_error", response.status);

    let user;
    try {
        user = await response.json();
    } catch {
        return adminResult(503, "supabase_invalid_response");
    }
    if (typeof user?.id !== "string") return adminResult(503, "supabase_invalid_response");
    if (user.is_anonymous) return adminResult(403, "anonymous_session");
    const identity = Array.isArray(user.identities) &&
        user.identities.find(item => item?.provider === "discord" && /^\d{17,20}$/.test(item.id));
    if (!identity) return adminResult(403, "missing_discord_identity");

    const discord = identity.id;
    const data = identity.identity_data;
    const profile = user.user_metadata;
    const avatarUrl = [data?.avatar_url, data?.picture, profile?.avatar_url, profile?.picture]
        .map(value => discordAvatar(value, discord)).find(Boolean) ?? null;
    const globalName = [data?.global_name, data?.custom_claims?.global_name].map(displayName).find(Boolean);
    const name = globalName ?? [data?.full_name, data?.name, data?.preferred_username, data?.user_name]
        .map(displayName).find(Boolean);
    return { status: 200, userId: user.id.toLowerCase(), discord, name, globalName, avatarUrl };
}

async function adminStatus(request, env) {
    const owner = env.STORIES_ADMIN_USER_ID?.trim().toLowerCase();
    const discord = env.STORIES_ADMIN_DISCORD_ID?.trim();
    if (!/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(owner ?? "")) {
        return adminResult(503, "invalid_admin_user_id");
    }
    if (!/^\d{17,20}$/.test(discord ?? "")) return adminResult(503, "invalid_admin_discord_id");

    const account = await authenticatedDiscord(request, env);
    if (account.status !== 200) return account;
    if (!ownerAccount(env, account)) return adminResult(403, "admin_mismatch");
    return account;
}

function displayName(value) {
    return typeof value === "string"
        ? [...value.replace(/[\p{Cc}\u202A-\u202E\u2066-\u2069]/gu, " ").trim()].slice(0, 48).join("") || null
        : null;
}

function discordAvatar(value, owner) {
    if (typeof value !== "string" || value.length > 512) return null;
    try {
        const url = new URL(value);
        if (url.protocol !== "https:" || url.username || url.password || url.port ||
            !["cdn.discordapp.com", "media.discordapp.net"].includes(url.hostname)) return null;
        const avatar = /^\/avatars\/(\d{17,20})\/((?:a_)?[0-9a-f]{32})\.(?:png|jpe?g|webp|gif)$/.exec(url.pathname);
        if (avatar && (owner == null || avatar[1] === owner)) {
            return `https://cdn.discordapp.com/avatars/${avatar[1]}/${avatar[2]}.png?size=128`;
        }
        const defaultAvatar = /^\/embed\/avatars\/([0-5])\.png$/.exec(url.pathname);
        return defaultAvatar ? `https://cdn.discordapp.com/embed/avatars/${defaultAvatar[1]}.png` : null;
    } catch {
        return null;
    }
}

async function storyAvatar(value) {
    const url = discordAvatar(value);
    if (!url) return json({ error: "not_found" }, 404);
    try {
        const picture = await fetch(url, { redirect: "manual", signal: AbortSignal.timeout(4000) });
        if (!picture.ok || !picture.body || !picture.headers.get("Content-Type")?.startsWith("image/png")) {
            return json({ error: "not_found" }, 404);
        }
        const reader = picture.body.getReader();
        try {
            let size = 0;
            const chunks = [];
            for (;;) {
                const { done, value: chunk } = await reader.read();
                if (done) break;
                size += chunk.byteLength;
                if (size > 128_000) return json({ error: "not_found" }, 404);
                chunks.push(chunk);
            }
            if (size === 0) return json({ error: "not_found" }, 404);
            return new Response(new Blob(chunks), { headers: { ...headers, "Content-Type": "image/png" } });
        } finally {
            await reader.cancel().catch(() => {});
        }
    } catch {
        return json({ error: "unavailable" }, 503);
    }
}

async function readPublication(request) {
    if (!request.headers.get("Content-Type")?.startsWith("application/json") || !request.body) return null;
    const reader = request.body.getReader();
    const decoder = new TextDecoder();
    let size = 0;
    let raw = "";
    try {
        for (;;) {
            const { done, value } = await reader.read();
            if (done) break;
            size += value.byteLength;
            if (size > MAX_BODY_BYTES) return null;
            raw += decoder.decode(value, { stream: true });
        }
        const body = JSON.parse(raw + decoder.decode());
        const cards = body?.cards;
        if (!Array.isArray(cards) || cards.length < 1 || cards.length > 4) return null;
        const result = [];
        for (const card of cards) {
            if (typeof card?.text !== "string" || card.text.length > 280 ||
                Object.keys(card).some(key => key !== "text" && key !== "image")) return null;
            const image = card.image ?? null;
            if (image !== null && (typeof image !== "string" || image.length > MAX_IMAGE_LENGTH ||
                !/^\/9j\/[A-Za-z0-9+/]*={0,2}$/.test(image) || image.length % 4 !== 0)) return null;
            const text = card.text.trim();
            if (!text && !image) return null;
            result.push({ text, image });
        }
        const audio = body.audio ?? null;
        if (audio !== null) {
            if (typeof audio.title !== "string" || !audio.title.trim() || audio.title.length > 160 ||
                typeof audio.artist !== "string" || audio.artist.length > 160 ||
                !Number.isInteger(audio.durationMs) || audio.durationMs < 15_000 || audio.durationMs > 30_000 ||
                typeof audio.data !== "string" || audio.data.length > MAX_AUDIO_LENGTH ||
                !/^[A-Za-z0-9+/]+={0,2}$/.test(audio.data) || audio.data.length % 4 !== 0 ||
                atob(audio.data.slice(0, 16)).slice(4, 8) !== "ftyp") return null;
        }
        return { cards: result, audio, avatar: body.avatar, authorName: displayName(body.authorName) };
    } catch {
        return null;
    } finally {
        await reader.cancel().catch(() => {});
    }
}

function storyInfo(story) {
    return {
        id: story.id,
        publishedAt: story.published_at,
        expiresAt: story.expires_at,
        hasAvatar: Boolean(story.avatar_url),
        authorName: story.author_name ?? (story.author_discord_id == null ? "Nick" : "Discord"),
        official: story.author_discord_id == null,
        cardCount: story.card_count,
        audio: story.audio_duration == null ? null : {
            title: story.audio_title, artist: story.audio_artist, durationMs: story.audio_duration,
        },
    };
}

function audioResponse(request, encoded) {
    const bytes = Uint8Array.from(atob(encoded), value => value.charCodeAt(0));
    const responseHeaders = { ...headers, "Content-Type": "audio/mp4", "Accept-Ranges": "bytes" };
    const range = request.headers.get("Range");
    if (!range) return new Response(bytes, { headers: { ...responseHeaders, "Content-Length": bytes.length } });
    const match = /^bytes=(\d*)-(\d*)$/.exec(range);
    if (match && (match[1] || match[2])) {
        const start = match[1] ? Number(match[1]) : Math.max(0, bytes.length - Number(match[2]));
        const end = match[1] && match[2] ? Math.min(Number(match[2]), bytes.length - 1) : bytes.length - 1;
        if (Number.isSafeInteger(start) && Number.isSafeInteger(end) && start <= end && start < bytes.length) {
            return new Response(bytes.subarray(start, end + 1), {
                status: 206,
                headers: { ...responseHeaders, "Content-Length": end - start + 1,
                    "Content-Range": `bytes ${start}-${end}/${bytes.length}` },
            });
        }
    }
    return new Response(null, { status: 416, headers: { ...responseHeaders, "Content-Range": `bytes */${bytes.length}` } });
}

async function storyLikes(request, env, id, viewerList, searchParams) {
    if (!(viewerList ? request.method === "GET" : ["GET", "PUT", "DELETE"].includes(request.method))) {
        return json({ error: "method_not_allowed" }, 405);
    }
    const account = await authenticatedDiscord(request, env);
    if (account.status !== 200) return json({ error: "likes_unavailable" }, account.status);

    const now = Date.now();
    const story = await env.DB.prepare("SELECT author_discord_id FROM story_publications WHERE id = ?1 AND expires_at > ?2")
        .bind(id, now).first();
    if (!story || (story.author_discord_id != null && communityMode(env) === "off" && !ownerAccount(env, account))) {
        return json({ error: "not_found" }, 404);
    }
    if (viewerList) {
        if (!ownerAccount(env, account) && story.author_discord_id !== account.discord) {
            return json({ error: "unauthorized" }, 403);
        }
        const offset = Number(searchParams.get("offset") ?? "0");
        if (!Number.isSafeInteger(offset) || offset < 0) return json({ error: "invalid_offset" }, 400);
        const { results } = await env.DB.prepare(`
            SELECT display_name FROM story_likes WHERE story_id = ?1
            ORDER BY liked_at DESC, discord_id LIMIT 51 OFFSET ?2
        `).bind(id, offset).all();
        return json({ names: results.slice(0, 50).map(row => row.display_name), hasMore: results.length > 50 });
    }
    if (request.method === "PUT") {
        await env.DB.prepare(`
            INSERT INTO story_likes (story_id, discord_id, display_name, liked_at)
            SELECT id, ?2, ?3, ?4 FROM story_publications WHERE id = ?1 AND expires_at > ?4
            ON CONFLICT(story_id, discord_id) DO UPDATE SET display_name = excluded.display_name
        `).bind(id, account.discord, account.name ?? "Discord", now).run();
    } else if (request.method === "DELETE") {
        await env.DB.prepare("DELETE FROM story_likes WHERE story_id = ?1 AND discord_id = ?2")
            .bind(id, account.discord).run();
    }
    const like = await env.DB.prepare("SELECT 1 AS liked FROM story_likes WHERE story_id = ?1 AND discord_id = ?2")
        .bind(id, account.discord).first();
    return json({ liked: Boolean(like) });
}

async function publishStory(request, env, account, official) {
    const publication = await readPublication(request);
    if (!publication) return json({ error: "invalid_story" }, 400);
    const id = crypto.randomUUID();
    const publishedAt = Date.now();
    const expiresAt = publishedAt + DAY_MS;
    const { cards, audio, avatar, authorName } = publication;
    const author = official ? null : account.discord;
    const name = official ? account.globalName ?? authorName ?? account.name ?? "Nick" : account.name ?? "Discord";
    const publicAvatar = discordAvatar(avatar, account.discord) ?? account.avatarUrl;
    const insert = await env.DB.prepare(`
        INSERT INTO story_publications
            (id, published_at, expires_at, cards, audio_title, audio_artist, audio_duration,
                audio_data, avatar_url, author_name, author_discord_id)
        SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11
        WHERE (SELECT COUNT(*) FROM story_publications
                WHERE expires_at > ?2 AND (author_discord_id IS NULL) = (?11 IS NULL)) < ?12
            AND (?11 IS NULL OR NOT EXISTS (SELECT 1 FROM story_publications
                WHERE author_discord_id = ?11 AND expires_at > ?2))
    `).bind(id, publishedAt, expiresAt, JSON.stringify(cards), audio?.title.trim() ?? null,
        audio?.artist.trim() ?? null, audio?.durationMs ?? null, audio?.data ?? null, publicAvatar, name,
        author, official ? ACTIVE_STORY_LIMIT : COMMUNITY_ACTIVE_LIMIT).run();
    if (insert.meta.changes === 0) return json({ error: "story_limit" }, 409);
    return json({ id, publishedAt, expiresAt }, 201);
}

async function communityAccount(request, env) {
    const account = await authenticatedDiscord(request, env);
    if (account.status !== 200) return json({ error: "unauthorized" }, account.status);
    const admin = ownerAccount(env, account);
    const allowed = canJoinCommunity(env, account.discord);
    if (request.method === "POST") {
        if (!admin && !allowed) return json({ error: "community_unavailable" }, 403);
        return publishStory(request, env, account, admin);
    }
    const { results } = await env.DB.prepare(`
        SELECT id FROM story_publications WHERE author_discord_id = ?1 AND expires_at > ?2
    `).bind(account.discord, Date.now()).all();
    return json({ accountKey: account.userId, admin, canPublish: admin || allowed, ownStories: results.map(row => row.id) });
}

async function reportStory(request, env, id) {
    const account = await authenticatedDiscord(request, env);
    if (account.status !== 200) return json({ error: "unauthorized" }, account.status);
    if (communityMode(env) === "off") return json({ error: "not_found" }, 404);

    // The reason is a short, fixed query value. The request has no user-written text or attachment.
    const reason = new URL(request.url).searchParams.get("reason");
    if (!REPORT_REASONS.has(reason)) return json({ error: "invalid_reason" }, 400);
    const now = Date.now();
    const story = await env.DB.prepare(`
        SELECT author_discord_id FROM story_publications WHERE id = ?1 AND expires_at > ?2
    `).bind(id, now).first();
    if (!story?.author_discord_id) return json({ error: "not_found" }, 404);
    if (story.author_discord_id === account.discord) return json({ error: "own_story" }, 403);

    const insert = await env.DB.prepare(`
        INSERT INTO story_reports (story_id, reporter_discord_id, reason, created_at)
        SELECT id, ?2, ?3, ?4 FROM story_publications
        WHERE id = ?1 AND expires_at > ?4
          AND (SELECT COUNT(*) FROM story_reports WHERE reporter_discord_id = ?2 AND created_at > ?4 - ?5) < 10
        ON CONFLICT(story_id, reporter_discord_id) DO NOTHING
    `).bind(id, account.discord, reason, now, DAY_MS).run();
    if (insert.meta.changes === 0) {
        const existing = await env.DB.prepare("SELECT 1 FROM story_reports WHERE story_id = ?1 AND reporter_discord_id = ?2")
            .bind(id, account.discord).first();
        if (!existing) return json({ error: "report_unavailable" }, 429);
    }
    return json({ reported: true });
}

async function moderation(request, env, suffix) {
    const account = await adminStatus(request, env);
    if (account.status !== 200) return json({ error: "unauthorized" }, account.status);
    const now = Date.now();
    if (!suffix && request.method === "GET") {
        const { results } = await env.DB.prepare(`
            SELECT p.id, p.author_name, r.reason, COUNT(*) AS total, MAX(r.created_at) AS newest
            FROM story_reports r JOIN story_publications p ON p.id = r.story_id
            WHERE r.dismissed = 0 AND p.expires_at > ?1
            GROUP BY p.id, r.reason ORDER BY newest DESC, p.id
        `).bind(now).all();
        return json({ reports: results.map(row => ({
            id: row.id, authorName: row.author_name ?? "Discord", reason: row.reason, count: row.total,
        })) });
    }
    const story = /^\/([a-f0-9-]{36})(\/audio)?$/.exec(suffix ?? "");
    if (story && request.method === "DELETE" && !story[2]) {
        await env.DB.prepare("UPDATE story_reports SET dismissed = 1 WHERE story_id = ?1").bind(story[1]).run();
        return json({ dismissed: true });
    }
    if (story && request.method === "GET") {
        if (story[2]) {
            const row = await env.DB.prepare(`
                SELECT audio_data FROM story_publications WHERE id = ?1 AND expires_at > ?2
            `).bind(story[1], now).first();
            return row?.audio_data ? audioResponse(request, row.audio_data) : json({ error: "not_found" }, 404);
        }
        const row = await env.DB.prepare(`
            SELECT ${STORY_FIELDS}, cards FROM story_publications WHERE id = ?1 AND expires_at > ?2
        `).bind(story[1], now).first();
        return row ? json({ serverTime: now, story: { ...storyInfo(row), cards: JSON.parse(row.cards) } }) :
            json({ error: "not_found" }, 404);
    }
    return json({ error: "method_not_allowed" }, 405);
}

export default {
    async fetch(request, env) {
        const { pathname, searchParams } = new URL(request.url);
        try {
            const mode = communityMode(env);
            if (pathname === "/api/community/account" && ["GET", "POST"].includes(request.method)) {
                return await communityAccount(request, env);
            }
            const review = /^\/api\/admin\/community\/reports(\/[a-f0-9-]{36}(?:\/audio)?)?$/.exec(pathname);
            if (review) return await moderation(request, env, review[1]);
            const report = /^\/api\/community\/stories\/([a-f0-9-]{36})\/report$/.exec(pathname);
            if (report && request.method === "POST") return await reportStory(request, env, report[1]);
            const ownStory = /^\/api\/community\/stories\/([a-f0-9-]{36})$/.exec(pathname);
            if (ownStory && request.method === "DELETE") {
                const account = await authenticatedDiscord(request, env);
                if (account.status !== 200) return json({ error: "unauthorized" }, account.status);
                const removed = await env.DB.prepare("DELETE FROM story_publications WHERE id = ?1 AND author_discord_id = ?2")
                    .bind(ownStory[1], account.discord).run();
                return removed.meta.changes ? json({ removed: true }) : json({ error: "not_found" }, 404);
            }
            const reactions = /^\/api\/stories\/([a-f0-9-]{36})\/likes(\/users)?$/.exec(pathname);
            if (reactions) return await storyLikes(request, env, reactions[1], Boolean(reactions[2]), searchParams);
            if (request.method === "GET") {
                const now = Date.now();
                if (pathname === "/api/stories" || pathname === "/api/community/stories") {
                    const community = pathname === "/api/community/stories" && mode !== "off";
                    const { results } = await env.DB.prepare(`
                        SELECT ${STORY_FIELDS}
                        FROM story_publications WHERE expires_at > ?1 ${community ? "" : "AND author_discord_id IS NULL"}
                        ORDER BY published_at, id LIMIT ?2
                    `).bind(now, community ? ACTIVE_STORY_LIMIT + COMMUNITY_ACTIVE_LIMIT : ACTIVE_STORY_LIMIT).all();
                    return json({ serverTime: Date.now(), stories: results.map(storyInfo), communityMode: mode });
                }
                const match = /^\/api\/stories\/([a-f0-9-]{36})(\/(?:audio|avatar))?$/.exec(pathname);
                if (match?.[2] === "/avatar") {
                    const row = await env.DB.prepare(
                        "SELECT avatar_url, expires_at FROM story_publications WHERE id = ?1 AND expires_at > ?2 AND (?3 = 1 OR author_discord_id IS NULL)",
                    ).bind(match[1], now, mode !== "off" ? 1 : 0).first();
                    if (!row?.avatar_url || row.expires_at <= Date.now()) return json({ error: "not_found" }, 404);
                    const avatar = await storyAvatar(row.avatar_url);
                    return row.expires_at > Date.now() ? avatar : json({ error: "not_found" }, 404);
                }
                if (match?.[2] === "/audio") {
                    const row = await env.DB.prepare(
                        "SELECT audio_data, expires_at FROM story_publications WHERE id = ?1 AND expires_at > ?2 AND (?3 = 1 OR author_discord_id IS NULL)",
                    ).bind(match[1], now, mode !== "off" ? 1 : 0).first();
                    return row?.audio_data && row.expires_at > Date.now() ?
                        audioResponse(request, row.audio_data) : json({ error: "not_found" }, 404);
                }
                if (match || pathname === "/api/story") {
                    const query = `SELECT ${STORY_FIELDS}, cards FROM story_publications`;
                    const story = match
                        ? await env.DB.prepare(query + " WHERE id = ?1 AND expires_at > ?2 AND (?3 = 1 OR author_discord_id IS NULL)").bind(match[1], now, mode !== "off" ? 1 : 0).first()
                        : await env.DB.prepare(query + " WHERE expires_at > ?1 AND author_discord_id IS NULL ORDER BY published_at DESC, id DESC LIMIT 1").bind(now).first();
                    const serverTime = Date.now();
                    if (!story || story.expires_at <= serverTime) return json({ serverTime, story: null });
                    const info = storyInfo(story);
                    if (searchParams.get("known") === story.id) return json({ serverTime, story: info });
                    return json({ serverTime, story: { ...info, cards: JSON.parse(story.cards) } });
                }
            }
            const removal = request.method === "DELETE" &&
                /^\/api\/admin\/story\/([a-f0-9-]{36})$/.exec(pathname);
            if (removal) {
                const { status } = await adminStatus(request, env);
                if (status !== 200) return json({ error: status === 503 ? "unavailable" : "unauthorized" }, status);
                const [deleted] = await env.DB.batch([
                    env.DB.prepare("DELETE FROM story_publications WHERE id = ?1").bind(removal[1]),
                    env.DB.prepare("DELETE FROM official_story WHERE id = ?1").bind(removal[1]),
                ]);
                return json({ removed: deleted.meta.changes > 0 });
            }
            if (pathname === "/api/admin/story" && ["GET", "POST"].includes(request.method)) {
                const account = await adminStatus(request, env);
                if (account.status !== 200) return json({ error: "unauthorized" }, account.status);
                if (request.method === "GET") return json({ canPublish: true });
                return await publishStory(request, env, account, true);
            }
            return json({ error: "not_found" }, 404);
        } catch (error) {
            console.error("Stories request failed", error.name);
            return json({ error: "unavailable" }, 503);
        }
    },

    async scheduled(controller, env) {
        await env.DB.batch([
            env.DB.prepare("DELETE FROM story_publications WHERE expires_at <= ?1").bind(controller.scheduledTime),
            env.DB.prepare("DELETE FROM official_story WHERE expires_at <= ?1").bind(controller.scheduledTime),
        ]);
    },
};
