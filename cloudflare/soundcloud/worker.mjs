const API = "https://api.soundcloud.com";
const TOKEN_ENDPOINT = "https://secure.soundcloud.com/oauth/token";
const TRACK_URN = /^soundcloud:tracks:[0-9]{1,20}$/;
const STREAM_ROUTE = /^\/tracks\/(soundcloud:tracks:[0-9]{1,20})\/stream\.m3u8$/;
const SEARCH_PATHS = new Map([["tracks", "/tracks"], ["artists", "/users"], ["playlists", "/playlists"]]);
const SEARCH_CURSOR = /^[A-Za-z0-9._~+=:\/-]{1,512}$/;
const noStore = { "Cache-Control": "no-store" };

function json(data, status = 200) {
  return Response.json(data, { status, headers: noStore });
}

function safeUrl(value, base, allowed) {
  if (!value) return null;
  try {
    const url = new URL(value, base);
    return url.protocol === "https:" && !url.username && !url.password && !url.port &&
      allowed(url.hostname) ? url : null;
  } catch {
    return null;
  }
}

const isCdn = host => host === "sndcdn.com" || host.endsWith(".sndcdn.com");
const isPlaybackHost = host => host === "playback.media-streaming.soundcloud.cloud" || isCdn(host);
const isStreamHost = host => host === "api.soundcloud.com" || isPlaybackHost(host);
const isSoundCloud = host => host === "soundcloud.com" || host === "www.soundcloud.com";

function artworkUrl(value) {
  const image = safeUrl(value, undefined, isCdn);
  if (!image) return null;
  image.pathname = image.pathname.replace(/-large(?=\.jpg$)/, "-t500x500");
  return image.href;
}

function publicTrack(track) {
  if (!TRACK_URN.test(track.urn) || track.access !== "playable" ||
      track.sharing !== "public" || !track.title || !track.user?.username) return null;
  const source = safeUrl(track.permalink_url, undefined, isSoundCloud);
  if (!source) return null;
  return {
    id: track.urn,
    title: track.title,
    artist: track.user.username,
    source: source.href,
    artwork: artworkUrl(track.artwork_url),
    durationMs: Number.isFinite(track.duration) ? track.duration : 0,
  };
}

function publicSearchLink(item, type) {
  const source = safeUrl(item?.permalink_url, undefined, isSoundCloud);
  const artist = type === "artists";
  const title = artist ? item?.username : item?.title;
  const subtitle = artist ? item?.full_name : item?.user?.username;
  if (!source || typeof title !== "string" || !title.trim() ||
      (!artist && item?.sharing !== "public")) return null;
  return {
    id: source.href,
    title,
    artist: typeof subtitle === "string" && subtitle !== title ? subtitle : "",
    source: source.href,
    artwork: artworkUrl(artist ? item.avatar_url : item.artwork_url),
  };
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method !== "GET") return json({ error: "method_not_allowed" }, 405);
    if (url.pathname === "/capabilities") return json({ searchTypes: [...SEARCH_PATHS.keys()] });
    if (url.pathname !== "/search" && !STREAM_ROUTE.test(url.pathname)) {
      return json({ error: "not_found" }, 404);
    }
    const ip = request.headers.get("CF-Connecting-IP") ?? "local";
    if (!(await env.REQUESTS.limit({ key: ip })).success) {
      return json({ error: "rate_limited" }, 429);
    }
    return env.SOUNDCLOUD.get(env.SOUNDCLOUD.idFromName("token")).fetch(request);
  },
};

export class SoundCloudApi {
  constructor(state, env) {
    this.state = state;
    this.env = env;
  }

  async token(rejected) {
    if (this.tokenRequest) return this.tokenRequest;
    this.tokenRequest = this.refreshToken(rejected);
    try {
      return await this.tokenRequest;
    } finally {
      this.tokenRequest = null;
    }
  }

  async refreshToken(rejected) {
    const cached = await this.state.storage.get("token");
    if (cached?.accessToken !== rejected && cached?.expiresAt > Date.now() + 60_000) {
      return cached.accessToken;
    }
    const basic = btoa(this.env.SOUNDCLOUD_CLIENT_ID + ":" + this.env.SOUNDCLOUD_CLIENT_SECRET);
    const exchange = params => fetch(TOKEN_ENDPOINT, {
      method: "POST",
      redirect: "manual",
      signal: AbortSignal.timeout(8_000),
      headers: {
        Authorization: "Basic " + basic,
        "Content-Type": "application/x-www-form-urlencoded",
      },
      body: new URLSearchParams(params),
    });
    let response;
    if (cached?.refreshToken) {
      response = await exchange({ grant_type: "refresh_token", refresh_token: cached.refreshToken });
    }
    if (!response || response.status === 400 || response.status === 401) {
      response = await exchange({ grant_type: "client_credentials" });
    }
    if (!response.ok) throw new Error("SoundCloud token exchange failed");
    const data = await response.json();
    if (!data.access_token || !(data.expires_in > 0)) throw new Error("Invalid token response");
    const token = {
      accessToken: data.access_token,
      refreshToken: data.refresh_token,
      expiresAt: Date.now() + Number(data.expires_in) * 1000,
    };
    await this.state.storage.put("token", token);
    return token.accessToken;
  }

  async api(url, accept = "application/json") {
    const call = token => fetch(url, {
      redirect: "manual",
      signal: AbortSignal.timeout(8_000),
      headers: { Authorization: "OAuth " + token, Accept: accept },
    });
    const token = await this.token();
    const response = await call(token);
    if (response.status !== 401) return response;
    await response.body?.cancel();
    return call(await this.token(token));
  }

  async search(url) {
    const query = url.searchParams.get("q")?.trim();
    if (!query || query.length > 120) return json({ error: "invalid_query" }, 400);
    const type = url.searchParams.get("type") ?? "tracks";
    const path = SEARCH_PATHS.get(type);
    const cursor = url.searchParams.get("cursor");
    if (!path || (cursor !== null && !SEARCH_CURSOR.test(cursor))) {
      return json({ error: "invalid_search_filter" }, 400);
    }
    const upstream = new URL(path, API);
    upstream.search = new URLSearchParams({ q: query, limit: "25", linked_partitioning: "true" });
    if (type === "tracks") upstream.searchParams.set("access", "playable");
    if (type === "playlists") upstream.searchParams.set("show_tracks", "false");
    if (cursor) upstream.searchParams.set("cursor", cursor);

    const response = await this.api(upstream);
    if (!response.ok) return this.upstreamError(response);
    const data = await response.json();
    const items = Array.isArray(data) ? data : data.collection;
    if (!Array.isArray(items)) throw new Error("Invalid search response");
    const next = safeUrl(data.next_href, API, host => host === "api.soundcloud.com");
    const nextCursor = next?.pathname === path ? next.searchParams.get("cursor") : null;
    const pagination = nextCursor && nextCursor !== cursor && SEARCH_CURSOR.test(nextCursor)
      ? { nextCursor } : {};
    // Keep tracks under the old key so existing app releases can still search.
    return type === "tracks"
      ? json({ tracks: items.map(item => item && publicTrack(item)).filter(Boolean), ...pagination })
      : json({ items: items.map(item => publicSearchLink(item, type)).filter(Boolean), ...pagination });
  }

  async stream(urn) {
    let stage = "track_metadata";
    try {
      // The URN is already validated by STREAM_ROUTE.
      const path = "/tracks/" + urn;
      const track = await this.api(API + path);
      if (!track.ok) return this.upstreamError(track, stage);
      if (!publicTrack(await track.json())) return json({ error: "unavailable", stage }, 404);

      stage = "stream_formats";
      const streams = await this.api(API + path + "/streams");
      if (!streams.ok) return this.upstreamError(streams, stage);
      const data = await streams.json();
      const location = [data.hls_aac_160_url, data.hls_aac_96_url]
        .map(value => safeUrl(value, API, isStreamHost)).find(Boolean);
      if (!location) return json({ error: "unavailable", stage }, 404);

      stage = "stream_manifest";
      return await this.manifest(location);
    } catch {
      return json({ error: "upstream_error", stage }, 502);
    }
  }

  async manifest(location) {
    for (let hops = 0; hops < 4; hops++) {
      if (isPlaybackHost(location.hostname)) return this.redirect(location);
      const response = await this.api(location, "application/vnd.apple.mpegurl, application/json, */*");
      if (response.status >= 300 && response.status < 400) {
        const target = safeUrl(response.headers.get("Location"), location, isStreamHost);
        if (!target) return json({ error: "unsupported_redirect", stage: "stream_manifest" }, 502);
        location = target;
        continue;
      }
      if (!response.ok) return this.upstreamError(response, "stream_manifest");
      const content = await response.text();
      if (content.length > 256_000) break;
      if (content.trimStart().startsWith("{")) {
        const data = JSON.parse(content);
        const target = safeUrl(data.url, location, isStreamHost);
        if (!target) break;
        location = target;
        continue;
      }
      if (!content.startsWith("#EXTM3U")) break;
      const absolute = value => {
        const url = safeUrl(value, location, isPlaybackHost);
        if (!url) throw new Error("Unsupported HLS URL");
        return url.href;
      };
      const rewritten = content.split(/\r?\n/).map(line => {
        if (!line.trim()) return line;
        if (!line.startsWith("#")) return absolute(line.trim());
        return line.replace(/URI="([^"]+)"/g, (_, value) => 'URI="' + absolute(value) + '"');
      }).join("\n");
      return new Response(rewritten, {
        headers: { ...noStore, "Content-Type": "application/vnd.apple.mpegurl" },
      });
    }
    return json({ error: "invalid_stream", stage: "stream_manifest" }, 502);
  }

  redirect(url) {
    return new Response(null, { status: 302, headers: { ...noStore, Location: url.href } });
  }

  upstreamError(response, stage) {
    const details = { stage, upstreamStatus: response.status };
    if (response.status === 429) return json({ ...details, error: "rate_limited" }, 429);
    if (response.status === 403 || response.status === 404) {
      return json({ ...details, error: "unavailable" }, 404);
    }
    return json({ ...details, error: "upstream_error" }, 502);
  }

  async fetch(request) {
    try {
      if (!this.env.SOUNDCLOUD_CLIENT_ID || !this.env.SOUNDCLOUD_CLIENT_SECRET) {
        return json({ error: "not_configured" }, 503);
      }
      const url = new URL(request.url);
      if (url.pathname === "/search") return await this.search(url);
      const urn = url.pathname.match(STREAM_ROUTE)?.[1];
      return urn ? await this.stream(urn) : json({ error: "not_found" }, 404);
    } catch {
      return json({ error: "upstream_error" }, 502);
    }
  }
}
