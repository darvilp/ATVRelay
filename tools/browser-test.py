"""Run by WebTest with ATV_BROWSER_TEST=1. Only touches the loopback fixture."""
import os, sys, ssl, base64, hashlib, json, http.client
from pathlib import Path
from playwright.sync_api import sync_playwright, expect
from cryptography import x509
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

url, invitation, expected_pin = sys.argv[1:]
assert url == 'http://127.0.0.1:8844'
cert = ssl.get_server_certificate(('127.0.0.1',8845))
key = x509.load_pem_x509_certificate(cert.encode()).public_key().public_bytes(Encoding.DER,PublicFormat.SubjectPublicKeyInfo)
assert 'sha256/'+base64.b64encode(hashlib.sha256(key).digest()).decode() == expected_pin
# The QR-pinned key above is the identity anchor, independent of the test IP.
context=ssl.create_default_context(cadata=cert)
context.check_hostname=False
native=http.client.HTTPSConnection('127.0.0.1',8845,context=context,timeout=12)
native.request('POST','/v1/pair',json.dumps({'operationId':'native-test-operation','name':'Phone'}),
    {'X-ATVRelay':'1','Content-Type':'application/json'})
response=native.getresponse()
assert response.status==200,response.status
pair=json.loads(response.read())
assert len(pair['code'])==6 and 'pending' in pair and 'token' not in pair
native.close()
http=http.client.HTTPConnection('127.0.0.1',8844,timeout=12)
http.request('POST','/v1/visits','{}',{'Origin':'https://example.invalid','X-ATVRelay':'1','Content-Type':'application/json'})
assert http.getresponse().status==403
http.close()
with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path=os.environ.get('ATV_CHROMIUM', '/usr/bin/chromium'), args=['--no-sandbox','--disable-background-networking'])
    page=browser.new_page(viewport={'width':412,'height':840})
    page.set_default_timeout(18000)
    errors=[]
    page.on('pageerror', lambda e:errors.append(str(e)))
    page.goto(url+'/#'+invitation)
    expect(page.locator('#status')).to_have_text('Connected')
    assert page.url==url+'/'
    def button(name):
        return page.get_by_role('button',name=name,exact=True)
    def lose_ack(route):
        result=route.fetch()
        assert result.status==200
        route.abort()
    page.route('**/v1/items',lose_ack,times=1)
    page.locator('#entry').fill('hello')
    button('Send to Inbox').click()
    button('Retry').click()
    expect(page.locator('#history')).to_contain_text('Saved to Inbox')
    page.locator('#entry').fill('hello')
    button('Send to Inbox').click()
    expect(page.get_by_text('Saved to Inbox',exact=True)).to_have_count(2)
    data=bytes(i%251 for i in range(65538))
    with page.expect_file_chooser() as picker:
        page.locator('#browse').click()
    picker.value.set_files(dict(name='probe.part',mimeType='application/octet-stream',buffer=data))
    expect(page.get_by_text('Saved to Inbox',exact=True)).to_have_count(3)
    signed=Path('../phone/build/outputs/apk/debug/phone-debug.apk')
    if signed.exists():
        page.locator('#files').set_input_files(signed)
        page.locator('#save').click()
        expect(page.get_by_text('Saved to Inbox',exact=True)).to_have_count(4,timeout=60000)
    page.set_viewport_size({'width':1366,'height':850})
    def drop_apk():
        page.evaluate("""() => {
            const transfer=new DataTransfer();
            transfer.items.add(new File([Uint8Array.from({length:65538},(_,i)=>i%251)],'sample.apk',{type:'application/vnd.android.package-archive'}));
            document.querySelector('#drop').dispatchEvent(new DragEvent('drop',{bubbles:true,dataTransfer:transfer}));
        }""")
        expect(page.locator('#apk')).to_be_visible()
    drop_apk()
    page.locator('#save').click()
    expect(page.get_by_text('Saved to Inbox',exact=True)).to_have_count(5 if signed.exists() else 4)
    drop_apk()
    page.route('**/content',lose_ack,times=1)
    button('Install on TV').click()
    button('Retry').click()
    expect(page.locator('#history')).to_contain_text('Waiting for Android confirmation')
    page.locator('#entry').fill('https://video.example/a.mp4')
    button('Play now').click()
    expect(page.locator('#remote')).to_be_visible()
    button('Pause').click()
    expect(button('Play')).to_be_visible()
    button('Send').click()
    page.locator('#entry').fill('https://other.example/b.mp4')
    button('Add to queue').click()
    expect(page.locator('#history')).to_contain_text('Added to queue')
    button('Queue').click()
    expect(page.locator('#upcoming')).to_contain_text('other.example')
    button('Send').click()
    drop_apk()
    button('Disconnect').click()
    expect(page.locator('#filename')).to_be_empty()
    expect(page.locator('#login')).to_be_visible()
    assert not errors,errors
    browser.close()
