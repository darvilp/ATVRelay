// Loaded inside the TV WebView. No native object or app credentials are exposed.
// Only the top document can report a player rectangle. Each frame can operate
// its own HTML video, never its cross-origin child's DOM.
(() => {
  'use strict'
  if (location.protocol !== 'https:' || window.__atvPlayer) return
  const isTop = window === parent
  let target, port, last, lastAt = 0, sequence = 0, scrolled = false, fullPage = false
  const clock = () => performance.now()
  function pick(doc, view, includeFrames, allowScroll = false) {
    const nodes = doc.querySelectorAll(includeFrames ? 'video, iframe' : 'video')
    const candidates = []
    for (let i = 0; i < Math.min(100, nodes.length); i++) {
      const node = nodes[i]
      if (node.tagName === 'IFRAME' && !node.allowFullscreen &&
          !/\bfullscreen\b/i.test(node.allow || '')) continue
      const r = node.getBoundingClientRect()
      if (r.width < view.innerWidth * .42 || r.height < view.innerHeight * .2 ||
          r.width > view.innerWidth + 2 || r.height > view.innerHeight + 2 ||
          r.width > r.height * 3 || r.left < -1 || r.right > view.innerWidth + 1 ||
          r.bottom < -view.innerHeight || r.top > view.innerHeight * 2) continue
      const style = view.getComputedStyle(node)
      if (style.visibility !== 'visible' || Number(style.opacity) < .5) continue
      candidates.push({node, r, area: r.width * r.height})
    }
    candidates.sort((a, b) => b.area - a.area)
    const first = candidates[0]
    if (!first || (candidates[1] && candidates[1].area > first.area * .55)) return null
    const {node, r} = first
    if (r.top < -1 || r.bottom > view.innerHeight + 1) {
      if (allowScroll && isTop && doc === document && !scrolled && includeFrames) {
        scrolled = true
        node.scrollIntoView({block: 'center', behavior: 'instant'})
      }
      return null
    }
    // Keep page prompts and overlays reachable instead of hiding them in a crop.
    for (const [x,y] of [[.5,.5],[.08,.08],[.92,.08],[.08,.92],[.92,.92]]) {
      const hit = doc.elementFromPoint(r.left + x*r.width, r.top + y*r.height)
      if (hit !== node && !(node.tagName === 'VIDEO' && hit &&
          node.parentElement !== doc.body && node.parentElement.contains(hit))) return null
    }
    return first
  }

  function media(video, action, value) {
    if (!video || video.mediaKeys || video.readyState < 1 || video.error) return null
    const ranges = video.seekable
    const live = video.duration === Infinity
    const seekable = ranges.length > 0
    switch (action) {
      case 'play': video.play().catch(() => {}); break
      case 'pause': video.pause(); break
      case 'mute': video.muted = value === 1; break
      case 'seek':
        if (seekable && Number.isFinite(value))
          video.currentTime = Math.max(ranges.start(0), Math.min(value / 1000, ranges.end(ranges.length-1)))
        break
      case 'live': if (live && seekable) video.currentTime = ranges.end(ranges.length-1); break
      case 'speed': if (Number.isFinite(value) && value >= .5 && value <= 2) video.playbackRate = value; break
      case 'volume': if (Number.isFinite(value) && value >= 0 && value <= 1) video.volume = value; break
    }
    return {playing: !video.paused && !video.ended, waiting: video.readyState < 3, muted: video.muted,
      position: Math.round(video.currentTime * 1000), duration: live ? 0 : Math.round(video.duration * 1000),
      seekable, live, ended: video.ended, rate: video.playbackRate}
  }

  function select(node) {
    if (node === target) return
    if (port) port.close()
    port = null
    last = null
    target = node
    sequence++
  }

  function sample(action, value) {
    try {
      if (action !== 'focus') scrolled = false
      if (action === 'page') fullPage = true
      else if (action === 'focus' || !action) fullPage = false
      // Keep the selected video controllable while the user scrolls the full
      // page. A removed frame always loses its channel.
      const found = fullPage && target && target.isConnected
        ? {node: target, r: target.getBoundingClientRect()}
        : pick(document, window, true, action === 'focus')
      select(found && found.node)
      if (!target) return null
      let state
      if (target.tagName === 'VIDEO') {
        state = media(target, action, value)
      } else if (target.contentDocument) {
        // Same-origin fallback for WebViews without document-start scripts.
        const inner = pick(target.contentDocument, target.contentWindow, false)
        state = media(inner && inner.node, action, value)
      } else {
        if (!port || clock() - lastAt > 2400) {
          if (port) port.close()
          const channel = new MessageChannel()
          port = channel.port1
          lastAt = clock()
          last = null
          port.onmessage = event => {
            if (event.target !== port) return
            lastAt = clock()
            last = event.data
          }
          target.contentWindow.postMessage('atvrelay:video:1', '*', [channel.port2])
        }
        port.postMessage({action, value})
        const m = last
        // Don't forward arbitrary objects from a frame into evaluateJavascript.
        if (m && clock() - lastAt < 1600 && Number.isFinite(m.position) && Number.isFinite(m.duration))
          state = {playing: m.playing === true, waiting: m.waiting === true,
            position: m.position, duration: m.duration, live: m.live === true, muted: m.muted === true,
            seekable: m.seekable === true, ended: m.ended === true, rate: Number.isFinite(m.rate) ? m.rate : 1}
      }
      const r = found.r
      return {x: r.left, y: r.top, w: r.width, h: r.height, vw: innerWidth, vh: innerHeight,
        sequence, media: state || null}
    } catch (_) { return null }
  }

  if (isTop) {
    Object.defineProperty(window, '__atvPlayer', {value: sample})
  } else {
    let upstream
    addEventListener('message', event => {
      if (event.source !== parent || event.data !== 'atvrelay:video:1' || event.ports.length !== 1) return
      if (upstream) upstream.close()
      upstream = event.ports[0]
      upstream.onmessage = event => {
        const request = event.data || {}
        const result = sample(request.action, request.value)
        upstream.postMessage(result && result.media)
      }
    })
  }
})()
