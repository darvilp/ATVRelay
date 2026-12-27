"""Exercise the same script the TV installs, using intercepted HTTPS origins only."""
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / 'tv/src/main/assets/embedded.js'
WATCH = 'https://watch.example.test/episode?private=fixture'
FRAME = 'https://player.example.test/embed'
HEADER = '<meta name="viewport" content="width=device-width"><style>body{margin:0}</style>'
VIDEO = HEADER + """
<video style="width:100%;height:100%" playsinline autoplay muted></video>
<script>
const video = document.querySelector('video')
const canvas = document.createElement('canvas')
const draw = canvas.getContext('2d')
setInterval(() => draw.fillRect(0,0,100,100), 80)
video.srcObject = canvas.captureStream(12)
</script>"""
IFRAME = f'<iframe allowfullscreen style="border:0;width:934px;height:525px;margin:106px 8px" src="{FRAME}"></iframe>'


def check_embedded(browser):
    def create(html, modern=True):
        page = browser.new_page(viewport={'width': 960, 'height': 810})
        page.set_default_timeout(10000)
        if modern:
            page.add_init_script(path=SCRIPT)
        def fixture(route):
            if route.request.url in (WATCH, FRAME):
                return route.fulfill(status=200, content_type='text/html',
                                     body=html if route.request.url == WATCH else VIDEO)
            return route.abort()
        page.route('**/*', fixture)
        page.goto(WATCH)
        if not modern:
            page.evaluate(SCRIPT.read_text())
        return page

    # Chromium uses independent origins. No network, frame URLs or video bytes
    # pass through the control channel.
    page = create(HEADER + IFRAME)
    page.wait_for_function('() => window.__atvPlayer()?.media?.playing')
    result = page.evaluate('window.__atvPlayer()')
    assert [result[k] for k in ['x','y','w','h']] == [8,106,934,525]
    assert 'https' not in str(result)
    assert page.evaluate('document.querySelector("iframe").contentDocument === null')
    page.evaluate('window.__atvPlayer("pause")')
    page.wait_for_function('() => window.__atvPlayer()?.media?.playing === false')
    child = page.frame(url=FRAME)
    assert child.evaluate('video.paused')
    assert page.evaluate('window.__atvPlayer().media.muted')
    page.evaluate('window.__atvPlayer("mute", 0)')
    child.wait_for_function('() => !video.muted')
    page.evaluate('window.__atvPlayer("volume", .25)')
    child.wait_for_function('() => video.volume === .25')
    page.evaluate('window.__atvPlayer("play")')
    child.wait_for_function('() => !video.paused')
    page.evaluate('document.querySelector("iframe").remove()')
    assert page.evaluate('window.__atvPlayer()') is None
    page.close()

    legacy = create(HEADER + IFRAME, modern=False)
    assert legacy.evaluate('window.__atvPlayer().media') is None
    legacy.close()
    single = create(VIDEO, modern=False)
    single.wait_for_function('() => window.__atvPlayer()?.media?.playing')
    single.evaluate('window.__atvPlayer("pause")')
    assert single.evaluate('video.paused')
    single.close()
    split = create(HEADER + IFRAME.replace('525px','215px').replace('106px','8px') * 2)
    assert split.evaluate('window.__atvPlayer()') is None
    split.close()
    covered = create(HEADER + IFRAME + '<div style="position:fixed;inset:0;background:#555"></div>')
    assert covered.evaluate('window.__atvPlayer()') is None
    covered.close()

    # A focus request may scroll a partially clipped player into view once.
    # In full-page mode polling must leave the user's scroll position alone.
    below = create(HEADER + '<div style="height:650px"></div>' + IFRAME +
                   '<div style="height:720px"></div>')
    assert below.evaluate('window.__atvPlayer()') is None
    assert below.evaluate('scrollY') == 0
    below.evaluate("window.__atvPlayer('focus')")
    below.wait_for_function("() => window.__atvPlayer('focus')?.media?.playing")
    assert below.evaluate('scrollY') > 0
    below.evaluate('window.scrollTo(0,0)')
    assert below.evaluate('window.__atvPlayer()') is None
    assert below.evaluate('scrollY') == 0
    below.close()
