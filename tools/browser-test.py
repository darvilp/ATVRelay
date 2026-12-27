"""Run by WebTest with ATV_BROWSER_TEST=1. Only touches the loopback fixture."""
import os, sys, ssl, base64, hashlib, json, http.client
from pathlib import Path
sys.dont_write_bytecode = True
from embedded_test import check_embedded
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
def native(endpoint, body=None, token=None, status=200):
    conn=http.client.HTTPSConnection('127.0.0.1',8845,context=context,timeout=12)
    headers={} if endpoint=='info' else {'X-ATVRelay':'1','Content-Type':'application/json'}
    if token:
        headers['Authorization']='Bearer '+token
    try:
        conn.request('POST' if body is not None else 'GET','/v1/'+endpoint,
                     json.dumps(body) if body is not None else None,headers)
        response=conn.getresponse()
        assert response.status==status, (endpoint,response.status)
        return json.loads(response.read())
    finally:
        conn.close()

# The phone diagnostic must work before pairing and without app headers or a token.
info=native('info')
assert info['version']==1 and info['pin']==expected_pin and 'token' not in info
operation='native-test-operation'
request={'operationId':operation,'name':'Phone'}
pair=native('pair',request)
digest=hashlib.sha256((expected_pin+':'+operation).encode()).digest()
code=str((int.from_bytes(digest[:4],'big') % 1000000)).zfill(6)
assert pair['code']==code and 'pending' in pair and 'token' not in pair
native('state',token=pair['pending'],status=401)
poll={'pending':pair['pending']}
grant=native('poll',poll)
assert grant['code']==code and grant['token']
# Simulate lost replies over new TLS connections, then revoke the saved phone.
assert native('poll',poll)['token']==native('pair',request)['token']==grant['token']
state=native('state',token=grant['token'])
assert 'queue' in state and state['dpad'] and not state['current']
assert state['sitePlayer'] and state['embeddedPlayer'] and not state['sourcePhone']
site={'command':'site','operationId':'page-open-test','value':'https://video.example/watch?episode=2'}
for invalid in ('file:///private','http://video.example/','https://192.168.1.1/','https://user:secret@video.example/'):
    native('control',dict(site,value=invalid),grant['token'],status=400)
result=native('control',site,grant['token'])
assert site['value'] not in json.dumps(result)
native('control',site,grant['token']) # lost response must not reload the page
native('control',dict(site,value='https://video.example/other'),grant['token'],status=409)
def button_command(value):
    return {'command':'dpad','operationId':'tap-test-'+str(value),'value':value}
for value in ['up','down','left','right','ok','back']:
    cmd=button_command(value)
    native('control',cmd,grant['token'])
    native('control',cmd,grant['token'])  # lost response, no second tap
native('control',dict(cmd,value='ok'),grant['token'],status=409)
for invalid in ('home','power',23,None):
    native('control',button_command(invalid),grant['token'],status=400)
native('control',cmd,status=401)

guest_http=http.client.HTTPConnection('127.0.0.1',8844,timeout=12)
guest_http.request('POST','/v1/visits','{}',{'Origin':'https://example.invalid','X-ATVRelay':'1','Content-Type':'application/json'})
assert guest_http.getresponse().status==403
guest_http.close()
with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path=os.environ.get('ATV_CHROMIUM', '/usr/bin/chromium'), args=['--no-sandbox','--disable-background-networking'])
    page=browser.new_page(viewport={'width':412,'height':840})
    page.set_default_timeout(18000)
    errors=[]
    page.on('pageerror', lambda e:errors.append(str(e)))
    page.goto(url+'/#'+invitation)
    expect(page.locator('#status')).to_have_text('Connected')
    assert page.url==url+'/'
    # A real guest visit can control playback but cannot navigate the receiver.
    assert page.evaluate('''async () => {
        const headers = {'Authorization':'Bearer '+sessionStorage.getItem('visit'),
            'X-ATVRelay':'1','Content-Type':'application/json'};
        const state = await (await fetch('/v1/state',{headers})).json();
        const result = await fetch('/v1/control',{headers,method:'POST',
            body:JSON.stringify({operationId:'guest-button',command:'dpad',value:'ok'})});
        const site = await fetch('/v1/control',{headers,method:'POST',
            body:JSON.stringify({operationId:'guest-site',command:'site',value:'https://video.example/'})});
        const embed = await fetch('/v1/items',{headers,method:'POST',
            body:JSON.stringify({operationId:'guest-page',kind:'page',page:'https://video.example/',action:'play',route:'embedded',player:'auto'})});
        return !state.dpad && result.status===403 && !state.sitePlayer && site.status===403 &&
            !state.embeddedPlayer && embed.status===403;
    }''')
    if os.environ.get('ATV_CAPTURE_DIR'):
        folder=Path(os.environ['ATV_CAPTURE_DIR'])
        page.screenshot(path=folder/'browser-phone.png',full_page=True)
        page.set_viewport_size({'width':1280,'height':720})
        page.screenshot(path=folder/'browser-desktop.png',full_page=True)
        page.set_viewport_size({'width':412,'height':840})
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
    # The browser started an ordinary video. Pairing alone doesn't make a
    # different client its source phone.
    prior = native('state',token=grant['token'])
    switch = {'id':prior['current'],'operationId':'method-test','command':'method','value':'embedded'}
    assert prior['current'] and not prior['sourcePhone']
    native('control',switch,grant['token'],status=403)
    item = {'kind':'url','action':'play','operationId':'automatic-test','player':'auto','route':'auto',
            'url':'https://cdn.example/master.m3u8','page':'https://watch.example/episode?private=fixture'}
    receipt = native('items',item,grant['token'])
    assert native('items',item,grant['token'])['id']==receipt['id']
    switch['id']=receipt['id']
    after = native('control',switch,grant['token'])
    assert after['sourcePhone'] and after['current']==receipt['id']
    assert 'private=fixture' not in json.dumps([receipt,after])
    native('control',switch,grant['token'])
    native('control',dict(switch,value='direct/exo'),grant['token'],status=409)
    check_embedded(browser)
    browser.close()
native('access',{'command':'forget'},grant['token'])
native('state',token=grant['token'],status=401)
native('poll',poll,status=403)
