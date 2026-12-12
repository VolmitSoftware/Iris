# Iris relay

The Iris relay connects the Iris Studio app to Iris servers that accept no inbound connections. A server connects out to `/agent`; the app connects to `/app` and subscribes to one server by its fingerprint. The relay forwards the app's requests to that server and the answers back. `GET /healthz` reports connection counts.

Nothing uses it yet. Iris does not connect to a relay and the studio app does not either; this folder is the relay alone, so the server and app sides can be built against it.

Everything is in memory. The relay stores no tokens or frames and logs no payloads. A restart drops every connection, and servers and apps reconnect.

It is a copy of the Gloss relay (`gloss-web/sync-relay` in VolmitSoftware/Gloss, commit `d1b79c7`), which is itself a copy of the Animus relay with fixes. Each product runs its own relay, and the registration prefix keeps them apart. [Changes from the Gloss relay](#changes-from-the-gloss-relay) lists what differs, so fixes made there can be carried over.

## What the relay can see

The relay is a trusted pass-through. TLS protects traffic on the wire, but the relay process reads every frame it forwards, including bearer tokens and the pack data the studio shows. There is no end-to-end encryption between the app and the server, so whoever operates the relay can read the traffic it forwards.

The relay does not check tokens. The server checks each forwarded request the same way as a direct one.

A server proves its key when it registers (see [Server](#server-agent)), so the relay knows which fingerprint it is talking to. The app should still check, before it sends a token, that it reached the key it paired with: the Gloss and Animus editors send a random challenge with `GET /v1/hello` and verify the server's Ed25519 signature over it. That check is the server's and the app's job; the relay only forwards it.

## The app's Origin

The relay accepts an `/app` connection only when its `Origin` header is one of `ALLOWED_APP_ORIGINS`. Every origin must be `http` or `https` with a host, so the packaged app's page, a `file://` document, cannot be listed. The app opens the relay connection from its main process instead and sends `Origin: https://iris-studio.invalid`, the default.

`.invalid` is reserved (RFC 2606) and never resolves, so no web page can carry that origin. That is what the check protects: a site a user happens to visit cannot reach the relay with the user's tokens. It does not stop other programs, which can send any header they like; the token and the server's proof do that.

## Relay protocol

Frames are JSON text messages, one object each. Golden frames live in `test/fixtures/relay` (listed in its `index.json`), and `test/fixtures/relay-handshake.json` is the registration golden. The relay closes a connection that breaks a rule with an `error` frame and close code 4008. A message whose frame headers announce more than `MAX_FRAME_BYTES` (one frame, or continuation frames together) ends the TCP connection at once, before the payload is read.

| From | To | Frame types |
| --- | --- | --- |
| Server | Relay | `register`, `response`, `event`, `close` |
| Relay | Server | `challenge`, `registered`, `request`, `close`, `error` |
| App | Relay | `subscribe`, `request`, `close` |
| Relay | App | `subscribed`, `status`, `response`, `event`, `close`, `error` |

Bodies are JSON values. Binary answers, such as map tiles, travel as text inside them (base64), so a server should compress them first; a frame holds at most 1 MiB.

### Addresses

The caller's address comes from `X-Forwarded-For` only when `TRUSTED_PROXY_HOPS` says proxies sit in front of the relay. With the default of 1 (one front end, such as a container host's load balancer), it is the last entry, the one that front end appends. With N hops it is the Nth entry from the end. With 0 it is the socket peer, and the header is ignored. When the header has fewer entries than trusted hops, or that entry is not an IP address, the socket peer is used. The address is used for the per-address limits, which count an IPv6 address by its /64, and is forwarded to the server.

A relay that apps reach directly must set `TRUSTED_PROXY_HOPS=0`; otherwise any client can choose its own address.

Each address may hold `MAX_SERVER_CONNECTIONS_PER_ADDRESS` `/agent` connections and `MAX_APP_CONNECTIONS_PER_ADDRESS` `/app` connections, registered or not. Past that the upgrade gets 503.

### Server, `/agent`

1. The relay sends `{"type":"challenge","protocol":1,"nonce":"<32 bytes, base64url>"}`.
2. The server answers within 10 s with `{"type":"register","protocol":1,"serverKey":"<raw 32-byte Ed25519 key, base64url>","signature":"<base64url>"}`. The signature is Ed25519 over the UTF-8 text `iris-relay/1 ` followed by the nonce. A server that signs with another product's prefix, such as `gloss-relay/1 `, is refused.
3. The relay replies `{"type":"registered","fingerprint":"sha256:<hex>"}`, the SHA-256 of the raw key. A newer registration with the same key replaces the older connection.
4. The relay sends `request` frames with its own ids. The server answers each with one `response` frame. For `GET /v1/events` a 2xx response opens a stream: the server sends `{"type":"event","id":N,"event":{...}}` frames until it sends `{"type":"close","id":N}` or the relay sends `close` for that id (the app stopped the stream or left, or the request timed out).

The server's handshake must carry no `Origin` header.

### App, `/app`

1. The handshake's `Origin` must equal one of `ALLOWED_APP_ORIGINS` exactly. Otherwise the relay answers 403.
2. Within 10 s the app sends `{"type":"subscribe","protocol":1,"fingerprint":"sha256:<hex>"}`. The relay answers `{"type":"subscribed","fingerprint":...,"online":true|false}`, and later `{"type":"status","online":...}` when the server connects or disconnects.
3. Within 30 s of subscribing the app must have an event stream the server accepted (a 2xx answer to `GET /v1/events`, which needs a valid token). Otherwise the relay closes it with a `timeout` error. Pairing fits in that time and then closes. At most `MAX_APPS_SIGNING_IN_PER_SERVER` apps, and `MAX_APPS_SIGNING_IN_PER_ADDRESS_PER_SERVER` from one address, may be subscribed to one server without having signed in; past that the subscription is closed with a `capacity` error. The rest of `MAX_APPS_PER_SERVER` is kept for apps that signed in.
4. The app sends `request` frames: `{"type":"request","id":N,"method":"GET|POST|DELETE","path":"/v1/...","headers":{...},"body":...}`. Ids are positive integers unique among the app's open requests. The relay answers with the same id. Before forwarding, it replaces `Origin` with the handshake's origin and `X-Forwarded-For` with the app's address, and removes `Forwarded` and `Host`.
5. Event streams use `GET /v1/events` with the token in `Authorization`. The app sends `{"type":"close","id":N}` to end a stream.

The relay answers some requests itself, with an error body (`{"error":{"code":...,"message":...}}`):

| Status | Code | When |
| ---: | --- | --- |
| 400 | `invalid-request` | The id is already in use on this connection |
| 413 | `too-large` | The request with the relay's headers would exceed the frame limit |
| 429 | `rate-limited` | Too many pending requests or streams on this connection |
| 503 | `busy` | The relay's total pending-request limit is reached |
| 503 | `server-offline` | The server is not connected, or disconnected before it answered |
| 504 | `timeout` | The server did not answer within `REQUEST_TIMEOUT_SECONDS` |

## Running locally

Needs Dart 3.13 or newer.

```sh
cd studio/relay
dart pub get
PORT=9801 BIND_ADDRESS=127.0.0.1 TRUSTED_PROXY_HOPS=0 dart run bin/relay.dart
```

Plain `ws://` should only be used on loopback; servers in production use `wss://`.

SIGTERM or SIGINT stops the relay: it stops accepting, closes every server and app connection with code 1001 (going away), and exits within about 2 seconds, so both sides dial again at once.

Checks, from this folder:

```sh
dart format --output=none --set-exit-if-changed lib bin test
dart analyze
dart test
```

## Settings

All settings are environment variables.

| Variable | Default | Purpose |
| --- | ---: | --- |
| `PORT` | `8080` | Listener port |
| `BIND_ADDRESS` | `0.0.0.0` | Listener address |
| `TRUSTED_PROXY_HOPS` | `1` | Proxies in front of the relay that append to `X-Forwarded-For`; 0 when apps connect directly |
| `ALLOWED_APP_ORIGINS` | `https://iris-studio.invalid` | Comma-separated exact origins (`scheme://host[:port]`, no wildcards) |
| `MAX_FRAME_BYTES` | `1048576` | Largest text frame in UTF-8 bytes |
| `MAX_APP_MESSAGES_PER_SECOND` | `120` | Frames per second from one app |
| `MAX_AGENT_MESSAGES_PER_SECOND` | `2000` | Frames per second from one server, not counting responses to waiting requests |
| `MAX_PENDING_PER_APP` | `64` | Unanswered requests per app |
| `MAX_STREAMS_PER_APP` | `4` | Event streams per app |
| `MAX_PENDING_GLOBAL` | `4096` | Unanswered requests in total |
| `MAX_APPS_PER_SERVER` | `64` | Apps subscribed to one server |
| `MAX_APPS_PER_ADDRESS_PER_SERVER` | `8` | Apps from one address subscribed to one server |
| `MAX_APPS_SIGNING_IN_PER_SERVER` | `16` | Apps subscribed to one server that have not signed in yet |
| `MAX_APPS_SIGNING_IN_PER_ADDRESS_PER_SERVER` | `2` | Apps from one address subscribed to one server that have not signed in yet |
| `MAX_SERVER_CONNECTIONS_PER_ADDRESS` | `32` | `/agent` connections from one address |
| `MAX_APP_CONNECTIONS_PER_ADDRESS` | `64` | `/app` connections from one address |
| `MAX_SERVERS` | `1000` | Registered servers |
| `MAX_APPS` | `4096` | App connections |
| `HANDSHAKE_TIMEOUT_SECONDS` | `10` | Time for a server to register |
| `SUBSCRIPTION_TIMEOUT_SECONDS` | `10` | Time for an app to subscribe |
| `SIGN_IN_TIMEOUT_SECONDS` | `30` | Time after subscribing for an app to open an accepted event stream |
| `REQUEST_TIMEOUT_SECONDS` | `60` | Time for a server to answer; a tile whose chunks are not generated yet can take about a minute |
| `PING_INTERVAL_SECONDS` | `30` | WebSocket ping interval; a peer that misses a pong is closed |

## Container hosting

The image is a compiled Dart binary, `iris-relay`, on distroless, running as the non-root user. It needs no volume.

```sh
cd studio/relay
docker build -t iris-relay .
docker run --rm -p 8080:8080 iris-relay
```

- Run exactly one instance. Routing is in memory, so a second instance would not see the first one's servers.
- Keep CPU allocated between frames (on Cloud Run, `--no-cpu-throttling`) so pings and timeouts keep running.
- Hosts that cap request time end WebSocket connections at that cap (Cloud Run: at most 60 minutes). Set it as high as the host allows; both sides reconnect.
- Serve the relay on its own hostname.
- Set `TRUSTED_PROXY_HOPS` to the number of proxies in front of the relay that append to `X-Forwarded-For`.

On Cloud Run (replace the project, region and repository):

```sh
cd studio/relay
gcloud artifacts repositories create iris --repository-format=docker --location=us-central1
gcloud builds submit --region us-central1 --tag us-central1-docker.pkg.dev/PROJECT/iris/iris-relay:1 .
gcloud run deploy iris-relay \
  --image us-central1-docker.pkg.dev/PROJECT/iris/iris-relay:1 \
  --region us-central1 \
  --allow-unauthenticated \
  --max-instances 1 \
  --no-cpu-throttling \
  --timeout 3600 \
  --concurrency 1000 \
  --cpu 1 --memory 512Mi
```

Cloud Run's front end answers paths ending in `z` itself, so `/healthz` on the `run.app` URL returns Google's 404 and never reaches the relay. From outside, check with a WebSocket handshake instead: `/app` with an allowed `Origin` upgrades (101), any other origin gets 403.

## Changes from the Gloss relay

- Registration prefix `iris-relay/1 ` instead of `gloss-relay/1 `; `test/fixtures/relay-handshake.json` and `relay/relay-register.0.json` carry a signature over it, made with the JDK's Ed25519 from the same seed and nonce (the same code reproduces the Gloss golden byte for byte)
- `ALLOWED_APP_ORIGINS` defaults to `https://iris-studio.invalid` (see [The app's Origin](#the-apps-origin))
- `REQUEST_TIMEOUT_SECONDS` defaults to 60 instead of 10
- The golden frames moved from the repository's `schema/editor/fixtures` into `test/fixtures`, with Iris names in the sample requests
- Package `iris_relay` (was `gloss_sync_relay`), binary `iris-relay`
