# ATVRelay v1 private implementation contract

The TV advertises `_atvrelay._tcp.` on port 8845 with its display name. Use HTTP on 8844 for the TV-hosted web page and pinned HTTPS on 8845 for native clients. Use the TV's numeric LAN address and port in `Host`. Never follow redirects on this API. The TV checks the same-origin browser header on guest writes and rejects browser origins on the native listener.

Send `X-ATVRelay: 1` on all API calls except `GET /v1/info`. After pairing or guest approval also send `Authorization: Bearer <token>`. POST bodies are UTF-8 JSON objects up to 65,536 bytes with `Content-Type: application/json`. PUT uploads use raw bytes and `application/octet-stream`. Provide an exact `Content-Length`. Expect a 4xx or 5xx status on failure and a JSON `error` message when available.

## Phone pairing

Dedicated pair QR text atvrelay://192.168.1.66:8845?pin=URLENCODED_PIN (pin is OkHttp CertificatePinner.pin, sha256/...). Scan or choose discovered/manual address and verify on TV. GET /v1/info -> {name,version:1,pin} public. POST /v1/pair {name,operationId:UUID} (HTTPS only) returns {pending:"pollToken",code:"123456"}; show this comparison code on phone, user matches on TV and approves. Poll POST /v1/poll {pending} -> {pending,code} until {token,name} or error. Persist host, name, pin, token. Reconnect by authenticated GET /v1/state after verifying pin. For manual/discovery use shared probePin(host,port) for first use and then ALWAYS pin. Use NSD discovery, filter to local addresses. Browser guest page POST /v1/visits {name,operationId,invite?} -> {pending} or {token,name}, same /poll. The guest QR carries the invite in the URL fragment. An authenticated guest can disconnect with `POST /v1/leave {}`.

Trusted phone POST /v1/access {command:"allowNext"|"close"|"approve"|"deny"|"forget",id?} Use the request ID for a browser decision. The forget action disconnects the calling phone. GET /v1/state includes extra fields requests:[{id,name}],allowNext:boolean,allowSeconds:int for trusted phone.

## Item API

POST /v1/items {operationId:UUID,kind:"text"|"url"|"file"|"stream"|"page",action:"send"|"open"|"download"|"install"|"play"|"next"|"queue",title, text?,url?,size?:Long,mime?,player?:"auto"|"exo"|"mpv"|"external",route?:"auto"|"direct"|"phone"|"ask"|"embedded",page?:public HTTPS watch URL,relay?:{url:"https://PHONE_IP:8846/opaque/...",pin:"sha256/...",token:"...",cached?:boolean,cachePath?:string},subtitle?:public https URL, quality?:height string, audio?:language, captions?:language,ifIdle?:boolean}. File PUT /v1/items/{id}/content. GET /v1/items/{id} and POST /v1/items/{id}/cancel {}. All return receipt {id,status:"upload"|"receiving"|"received"|"starting"|"stopped"|"playing"|"queued"|"waiting"|"installed"|"failed"|"opened"|"downloading"|"cancelled",bytes:Long,size:Long,title,message}. Only trusted phones can use relay objects. Phone service must use port 8846 at same phone IP as native controller, HTTPS, pinned with Authorization: `Bearer <relay.token>` for every request. Rewrite HLS playlists etc to point exclusively at opaque GET endpoints on this phone service. No arbitrary proxying. route phone only may omit direct URL, use route phone for phone file streams. Use kind stream for relay only, url for web URL. For ask use prompt on phone when TV state needsPhone is true, then command route value phone or stop. Phone file mime matters. File copies put in inbox only. Include title, kind, action, size for file.

## Playback state (GET /v1/state) and commands

{ name, busyDefault:"queue"|"play"|"ask", playerDefault:"auto"|"exo"|"mpv"|"external", current:"ID or empty",title,playing:boolean,outputActive:boolean,busy:boolean,position:Long,duration:Long (ms),route:"direct"|"phone"|"local"|"embedded",player:"exo"|"mpv"|"external"|"embedded"|"site",needsPhone:boolean,message:string,queue:[{id,title,needsPhone:boolean}],revision:Long,tracks:[{id,type:"audio"|"captions"|"quality",label,selected:boolean}],speed:number,volume:int (0-100 or -1 if unsupported) }. Poll while active. POST /v1/control {operationId:UUID,command:"play"|"pause"|"stop"|"seek"|"next"|"previous"|"volume"|"speed"|"track"|"player"|"route"|"start"|"up"|"down"|"remove"|"clear"|"retry", id:current or queue entry ID, revision?:Long (required for edits/start/clear), value?:string or number (seek ms, volume ABSOLUTE 0..100, track id, player or route)} -> fresh state. Queue excludes current. Target ID guards against stale actions.

## Embedded playback

A paired phone checks `embeddedPlayer` in state before sending a page. When absent, omit the page and skip embedded recovery. With consent, an automatic URL item can supply an optional public HTTPS `page`. A deliberate site item uses `kind=page`, `route=embedded`, `player=auto` and `page`, without a stream URL, relay or subtitle. Both accept play, next or queue. The TV retains the page address in memory only. A receipt of `opened` confirms the site session was requested. Use `outputActive` for observed media playback.

Only the originating paired client gets `sourcePhone=true` for the current item. It may send a single `method` command with its operation ID, the current ID and one of `auto`, `direct/exo`, `direct/mpv`, `phone/exo`, `phone/mpv` or `embedded`. Check `supportsDirect`, `supportsRelay`, `supportsMpv` and `supportsEmbedded` first. Check a local relay grant before choosing a phone method. The method replaces both route and player for the same item. It preserves the queue and device defaults.

A paired remote may send `focus` with `value=player` or `value=page`. Observe `looking`, `focused` and `canControl`. The normal playback commands apply to supported video. For site audio send `mute` with a boolean value and check `muted`. Check `seekable` before seeking. The full-page `site` command remains available on receivers advertising `sitePlayer`. It takes a watch URL as the value and uses the D-pad independently of the queue.

## Phone cache

Explicit caching uses an ordinary stream item with `route=phone` and `relay.cached=true`. A receiver advertising `cacheRecovery=true` also accepts an optional `relay.cachePath` for automatic route and automatic player. Omit it for older peers, forced methods, ineligible videos or when automatic caching is disabled. The path is `/media/<lowercase UUID>/video.mp4` or `/media/<lowercase UUID>/index.m3u8`. Resolve it on the pinned relay origin. Keep the original URL for overrides. Omit relay data from persistent queue state.

Only the original item grant accepts the following empty POST requests on the phone relay. Require the same bearer, pin, LAN address and port as media reads. No origin, query, body or alternate URL is accepted. These requests do not create a TV file or a new queue item.

| Path | Behavior |
| --- | --- |
| `/cache/prepare` | Start the writer once or check progress. Return 202 while buffering, 200 once progressive playback is ready, 204 if complete, or 503 if an interrupted writer may restart in full. |
| `/cache/finish` | Continue that download, allowing one fresh attempt after an I/O interruption. Return 202 while waiting or 204 when complete. |
| `/cache/cancel` | Release the temporary cache and cancel any writer. Return 204. |

A refused or failed cache returns 422. Treat other errors as unavailable. Poll pending responses every 1.2 seconds for up to 20 minutes per phase. Read cached media with the same authorization and range semantics. The TV reports `supportsCache` for eligible items, `preparingCache` while waiting and `cached` while preparing or playing from the cache. Stop, Skip and item replacement invalidate pending attempts.

## In-app navigation

The TV advertises `"dpad":true` in authenticated phone state. Hide the pad if absent. On the paired HTTPS connection send one `POST /v1/control` per tap, including when the playback ID is empty.

```json
{"operationId":"1270cc8a-492e-47a5-9791-24e990d7882f","command":"dpad","value":"right","id":""}
```

Values are `up`, `down`, `left`, `right`, `ok` and `back`. The separate commands `up` and `down` still reorder queue items. Use a unique operation ID per press. Replaying the same operation returns state without pressing again. A conflicting replay returns 409. Unknown buttons return 400 and guest visits receive 403. If the TV reports a blocked screen, use its physical remote. Back at Home has no effect.

## Implementation references

- [TV API and response codes](tv/src/main/java/dev/atvrelay/tv/Api.kt), [pairing and revocation](tv/src/main/java/dev/atvrelay/tv/Access.kt) and [receipts](tv/src/main/java/dev/atvrelay/tv/Inbox.kt)
- [Network and pinning](protocol/src/main/java/dev/atvrelay/protocol/Network.kt) and [phone relay listener](protocol/src/main/java/dev/atvrelay/protocol/Server.kt)
- [Playback and queue commands](tv/src/main/java/dev/atvrelay/tv/player/Playback.kt) and [guest client](tv/src/main/assets/app.js)
