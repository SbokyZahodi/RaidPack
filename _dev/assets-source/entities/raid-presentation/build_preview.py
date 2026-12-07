"""Self-contained model and sound review using the exported runtime meshes. No game/server."""
from pathlib import Path
import base64
import json

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[3]
ASSETS=ROOT/'mods/02-project-y-ai/src/main/resources/assets/examplemod'
SOUNDS=ROOT/'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/events'
meshes={name:json.loads((ASSETS/f'models/events/{name}.mesh.json').read_text())['faces']
        for name in ('air_cargo','rift_stabilizer','cargo_canopy')}
texture=base64.b64encode((ASSETS/'textures/events/field_equipment.png').read_bytes()).decode()
clips=[('airdrop_rotor','Транспорт'),('airdrop_canopy','Ткань купола'),('airdrop_land','Приземление'),
       ('rift_start','Запуск установки'),('rift_running','Работа под нагрузкой'),('rift_finish','Остановка')]
audio=''.join('<label>'+label+'<audio controls preload="none" src="data:audio/ogg;base64,'+
              base64.b64encode((SOUNDS/(name+'.ogg')).read_bytes()).decode()+'"></audio></label>' for name,label in clips)
template=r'''<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>
*{box-sizing:border-box}body{margin:0;color:var(--foreground);font-family:var(--font-sans),sans-serif}
.tools{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin-bottom:12px}button{padding:9px 13px;border:1px solid var(--border);border-radius:var(--radius);background:var(--secondary);color:var(--foreground);font:inherit;cursor:pointer}
button[aria-pressed=true]{color:var(--primary);border-color:var(--primary)}.hint{font-size:12px;color:var(--muted-foreground);line-height:1.5}
canvas{width:100%;height:470px;display:block;border-radius:var(--radius);background:radial-gradient(ellipse at 50% 45%,#3b413e,#151b1a);touch-action:none}
.caption{font-size:13px;line-height:1.6;margin:9px 0 16px}.audio{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
.audio label{font-size:12px;display:block;color:var(--muted-foreground)}audio{display:block;width:100%;height:33px;margin-top:5px}
@media(max-width:480px){canvas{height:380px}.audio{grid-template-columns:1fr}}
</style>
<div class="tools"><button data-model="air_cargo" aria-pressed="true">Аирдроп</button><button data-model="rift_stabilizer" aria-pressed="false">Установка</button><button id="canopy" aria-pressed="false">Показать купол</button><button id="reset">Сбросить ракурс</button></div>
<canvas id="view" aria-label="Трёхмерные модели груза и стабилизатора"></canvas>
<div class="caption" id="caption"></div><p class="hint">Потяните модель для поворота; колесо меняет масштаб. Это экспорт собственных моделей и фактур, а не запись из Minecraft. Шейдеры, окружение, эффекты и слышимость внутри игры требуют отдельной проверки.</p>
<div class="audio">__AUDIO__</div>
<script>
const meshes=__MESHES__;
const canvas=document.getElementById('view'),gl=canvas.getContext('webgl',{antialias:true,preserveDrawingBuffer:true});
if(!gl)throw Error('WebGL недоступен');
const vertex=`attribute vec3 p;attribute vec3 n;attribute vec2 uv;attribute vec3 tint;uniform mat4 vp;varying vec3 N;varying vec2 U;varying vec3 C;void main(){gl_Position=vp*vec4(p,1.);N=n;U=uv;C=tint;}`;
const fragment=`precision mediump float;varying vec3 N;varying vec2 U;varying vec3 C;uniform sampler2D tex;void main(){vec3 base=pow(texture2D(tex,U).rgb,vec3(2.2))*C;float l=.32+.73*max(dot(normalize(N),normalize(vec3(-.4,.8,-.6))),0.)+.13*max(dot(normalize(N),normalize(vec3(.8,.3,.3))),0.);gl_FragColor=vec4(pow(base*l,vec3(1./2.2)),1.);}`;
function shader(type,src){let s=gl.createShader(type);gl.shaderSource(s,src);gl.compileShader(s);if(!gl.getShaderParameter(s,gl.COMPILE_STATUS))throw Error(gl.getShaderInfoLog(s));return s}
let program=gl.createProgram();gl.attachShader(program,shader(gl.VERTEX_SHADER,vertex));gl.attachShader(program,shader(gl.FRAGMENT_SHADER,fragment));gl.linkProgram(program);if(!gl.getProgramParameter(program,gl.LINK_STATUS))throw Error(gl.getProgramInfoLog(program));gl.useProgram(program);
const texture=gl.createTexture();gl.bindTexture(gl.TEXTURE_2D,texture);let img=new Image();img.onload=()=>{gl.bindTexture(gl.TEXTURE_2D,texture);gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,img);gl.generateMipmap(gl.TEXTURE_2D);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.LINEAR);draw()};img.src='data:image/png;base64,__TEXTURE__';
let buffer=gl.createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,buffer);for(let [name,size,offset] of [['p',3,0],['n',3,12],['uv',2,24],['tint',3,32]]){let a=gl.getAttribLocation(program,name);gl.enableVertexAttribArray(a);gl.vertexAttribPointer(a,size,gl.FLOAT,false,44,offset)}
let selected='air_cargo',showCanopy=false,az=2.55,el=.36,zoom=1,target=1,distance=4.1,count=0;
function build(){let faces=[...meshes[selected]];if(selected==='air_cargo'&&showCanopy)faces.push(...meshes.cargo_canopy);
let vertices=[];for(let f of faces)for(let i of [0,1,2,0,2,3]){let v=f.v[i];vertices.push(...v.slice(0,3),...v.slice(5,8),...v.slice(3,5),...f.color.map(c=>c/255))}
// Metre grid in the same coordinate system, using a neutral atlas swatch.
const add=(x,y,z,X,Y,Z,c)=>{let f=[[x,y,z],[x,Y,Z],[X,Y,Z],[X,y,z]];for(let i of [0,1,2,0,2,3])vertices.push(...f[i],0,1,0,.12,.37,c,c,c)};
for(let i=-6;i<=6;i++){let v=i*.5;add(v-.002,-.015,-3,v+.002,-.015,3,.13);add(-3,-.015,v-.002,3,-.015,v+.002,.13)}
gl.bufferData(gl.ARRAY_BUFFER,new Float32Array(vertices),gl.STATIC_DRAW);count=vertices.length/11;
target=selected==='rift_stabilizer'?1.08:showCanopy?2.45:.53;distance=selected==='rift_stabilizer'?4.45:showCanopy?9.5:3.3;
document.getElementById('caption').textContent=selected==='rift_stabilizer'?'Полевая установка: катушки с изоляторами, блок конденсаторов, охлаждение, заземляющие кабели и приборная панель. Высота 2,22 м.':'Транспортный контейнер: силовая рама, отдельная крышка с прокладкой, стяжки, замки, ручки и дымовая шашка. Корпус 1,58 × 1,09 м; купол диаметром 4,9 м.';
draw()}
function norm(a){let l=Math.hypot(...a);return a.map(x=>x/l)}function cross(a,b){return [a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]]}function dot(a,b){return a.reduce((s,x,i)=>s+x*b[i],0)}
function mult(a,b){let r=new Float32Array(16);for(let c=0;c<4;c++)for(let row=0;row<4;row++)for(let k=0;k<4;k++)r[c*4+row]+=a[k*4+row]*b[c*4+k];return r}
function draw(){const dpr=Math.min(devicePixelRatio||1,2),w=Math.round(canvas.clientWidth*dpr),h=Math.round(canvas.clientHeight*dpr);if(canvas.width!==w||canvas.height!==h){canvas.width=w;canvas.height=h}gl.viewport(0,0,w,h);gl.clearColor(.075,.09,.085,0);gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT);gl.enable(gl.DEPTH_TEST);gl.disable(gl.CULL_FACE);
let d=distance*zoom,eye=[Math.sin(az)*Math.cos(el)*d,target+Math.sin(el)*d,Math.cos(az)*Math.cos(el)*d],center=[0,target,0],z=norm(eye.map((v,i)=>v-center[i])),x=norm(cross([0,1,0],z)),y=cross(z,x);
let view=new Float32Array([x[0],y[0],z[0],0,x[1],y[1],z[1],0,x[2],y[2],z[2],0,-dot(x,eye),-dot(y,eye),-dot(z,eye),1]);let f=1/Math.tan(.65/2),near=.05,far=80,proj=new Float32Array([f/(w/h),0,0,0,0,f,0,0,0,0,(far+near)/(near-far),-1,0,0,2*far*near/(near-far),0]);gl.uniformMatrix4fv(gl.getUniformLocation(program,'vp'),false,mult(proj,view));gl.drawArrays(gl.TRIANGLES,0,count)}
for(let b of document.querySelectorAll('[data-model]'))b.onclick=()=>{selected=b.dataset.model;for(let q of document.querySelectorAll('[data-model]'))q.setAttribute('aria-pressed',q===b);document.getElementById('canopy').disabled=selected!=='air_cargo';zoom=1;build()};
document.getElementById('canopy').onclick=()=>{showCanopy=!showCanopy;document.getElementById('canopy').setAttribute('aria-pressed',showCanopy);zoom=1;build()};document.getElementById('reset').onclick=()=>{az=2.55;el=.36;zoom=1;draw()};
let drag=null;canvas.onpointerdown=e=>{drag=[e.clientX,e.clientY];canvas.setPointerCapture(e.pointerId)};canvas.onpointerup=()=>drag=null;canvas.onpointercancel=()=>drag=null;canvas.onpointermove=e=>{if(!drag)return;az-=(e.clientX-drag[0])*.008;el=Math.max(-.15,Math.min(1.3,el+(e.clientY-drag[1])*.007));drag=[e.clientX,e.clientY];draw()};canvas.onwheel=e=>{e.preventDefault();zoom=Math.max(.45,Math.min(2.2,zoom*Math.exp(e.deltaY*.001)));draw()};new ResizeObserver(draw).observe(canvas);
for(let audio of document.querySelectorAll('audio'))audio.onplay=()=>{for(let other of document.querySelectorAll('audio'))if(audio!==other)other.pause()};build();
</script></html>'''
html=template.replace('__AUDIO__',audio).replace('__MESHES__',json.dumps(meshes,separators=(',',':'))).replace('__TEXTURE__',texture)
(HERE/'preview.html').write_text(html,encoding='utf-8')
print(HERE/'preview.html')
