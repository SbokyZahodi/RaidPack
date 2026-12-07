"""Inspect actual BlueMap tiles in headless Edge; never starts the game."""
import argparse, json, time, urllib.request
from pathlib import Path
from playwright.sync_api import sync_playwright

def inspect(output, target, delay=22, views=None):
    shots=views or [dict(name=output.name,target=target)]
    for _ in range(45):
        try:
            with urllib.request.urlopen('http://127.0.0.1:8100/',timeout=2) as response:
                if response.status==200:break
        except OSError:time.sleep(2)
    else:raise RuntimeError('BlueMap webserver not ready after waiting')
    with sync_playwright() as p:
        browser=p.chromium.launch(channel='msedge',headless=True,args=[
            '--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader',
            '--disable-web-security','--disable-dev-shm-usage'])
        try:
            page=browser.new_page(viewport={'width':1500,'height':1000},device_scale_factor=1)
            page.goto('http://127.0.0.1:8100/#'+shots[0]['target'],wait_until='domcontentloaded',timeout=45000)
            page.wait_for_function('window.bluemap && bluemap.mapViewer && bluemap.mapViewer.map',timeout=45000)
            page.wait_for_timeout(3500)
            page.evaluate('bluemap.updatePageAddress=()=>{}')
            for shot in shots:
                target=shot['target']
                if page.evaluate('bluemap.mapViewer.map.data.id')!=target.split(':')[0]:
                    page.evaluate('async id=>await bluemap.switchMap(id)',target.split(':')[0]);page.wait_for_timeout(800)
                page.evaluate("""async h=>{location.hash=h;await bluemap.loadPageAddress();
                    const a=h.split(':');if(a[9]==='free'){
                        bluemap.setFreeFlight(0,Number(a[2]));const c=bluemap.mapViewer.controlsManager;
                        c.position.set(Number(a[1]),Number(a[2]),Number(a[3]));
                        c.distance=Number(a[4]);c.rotation=Number(a[5]);c.angle=Number(a[6]);
                    }
                    const u=bluemap.mapViewer.data.uniforms;
                    Object.defineProperty(u.sunlightStrength,'value',{get:()=>1,set:()=>{},configurable:true});
                    Object.defineProperty(u.ambientLight,'value',{get:()=>.65,set:()=>{},configurable:true});
                    bluemap.mapViewer.markers.visible=false;
                    const low=bluemap.mapViewer.map.lowresTileManager;
                    for(const manager of (Array.isArray(low)?low:[low]))if(manager?.scene)manager.scene.visible=false;
                    for(const s of bluemap.mapViewer.markers.markerSets.values())s.visible=false;
                    bluemap.mapViewer.updateLoadedMapArea();
                }""",target)
                page.wait_for_timeout(shot.get('delay',delay)*1000)
                path=output.parent/shot['name']
                page.screenshot(path=str(path),timeout=45000)
                print(json.dumps(page.evaluate("""()=>({url:location.href,cam:bluemap.mapViewer._camera.position.toArray(),loadedCenter:bluemap.mapViewer.data.loadedCenter,hires:bluemap.mapViewer.data.loadedHiresViewDistance,mapState:bluemap.mapViewer.data.mapState})""")),flush=True)
        finally:browser.close()

if __name__=='__main__':
    a=argparse.ArgumentParser(description=__doc__);a.add_argument('output',type=Path)
    a.add_argument('--target',default='svalka:-3890:74:2515:125:0.4:0.78:0:0:perspective')
    a.add_argument('--delay',type=int,default=22);a.add_argument('--views',type=Path)
    o=a.parse_args();o.output.parent.mkdir(parents=True,exist_ok=True)
    inspect(o.output,o.target,o.delay,json.loads(o.views.read_text(encoding='utf8')) if o.views else None)
