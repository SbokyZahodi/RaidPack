import { deflateSync } from 'node:zlib';
import { writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { volumes, navigation } from './builder-scene.mjs';

// Dependency-free geometry rasterizer. Static model boxes, no textures or game rendering.
const crcTable = Array.from({length:256},(_,n)=>{let c=n;for(let k=0;k<8;k++)c=c&1?0xedb88320^(c>>>1):c>>>1;return c>>>0;});
function chunk(type, data) {
  const name=Buffer.from(type), body=Buffer.concat([name,data]); let crc=0xffffffff;
  for(const value of body)crc=crcTable[(crc^value)&255]^(crc>>>8);
  const out=Buffer.alloc(data.length+12);out.writeUInt32BE(data.length);name.copy(out,4);data.copy(out,8);out.writeUInt32BE((crc^0xffffffff)>>>0,out.length-4);return out;
}
export function png(width,height,pixels) {
  const header=Buffer.alloc(13);header.writeUInt32BE(width);header.writeUInt32BE(height,4);header[8]=8;header[9]=2;
  const rows=Buffer.alloc((width*3+1)*height);
  for(let y=0;y<height;y++)pixels.copy(rows,y*(width*3+1)+1,y*width*3,(y+1)*width*3);
  return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',header),chunk('IDAT',deflateSync(rows)),chunk('IEND',Buffer.alloc(0))]);
}
const glyphs={A:['010','101','111','101','101'],B:['110','101','110','101','110'],E:['111','100','110','100','111'],F:['111','100','110','100','100'],O:['111','101','101','101','111'],R:['110','101','110','101','101'],T:['111','010','010','010','010'],Y:['101','101','010','010','010'],I:['111','010','010','010','111'],S:['111','100','111','001','111'],N:['101','111','111','111','101'],H:['101','101','111','101','101'],W:['101','101','111','111','101'],'0':['111','101','101','101','111'],'1':['010','110','010','010','111'],'2':['110','001','010','100','111'],'3':['110','001','010','001','110'],'4':['101','101','111','001','001'],'5':['111','100','110','001','110'],'6':['111','100','111','101','111'],'7':['111','001','010','010','010'],'8':['111','101','111','101','111'],'9':['111','101','111','001','111'],'-':['000','000','111','000','000']};
export async function renderPreview(before,after,directory,changedLevels=[]) {
  const allFloors=[...new Set(navigation(before).components.concat(navigation(after).components).map(c=>c.y))].sort((a,b)=>a-b);
  const relevant=[...new Set(changedLevels.map(y=>allFloors.filter(f=>f<=y).at(-1)??y))];
  const floors=[...new Set([...relevant,...(allFloors.length?allFloors:[0])])].slice(0,6);
  const width=1200, height=floors.length*300, pixels=Buffer.alloc(width*height*3);
  for(let i=0;i<pixels.length;i+=3){pixels[i]=20;pixels[i+1]=26;pixels[i+2]=29;}
  const pixel=(x,y,color)=>{x=Math.round(x);y=Math.round(y);if(x<0||x>=width||y<0||y>=height)return;const i=(y*width+x)*3;pixels[i]=color[0];pixels[i+1]=color[1];pixels[i+2]=color[2];};
  const text=(label,x,y)=>{for(const c of label){for(let r=0;r<5;r++)for(let col=0;col<3;col++)if(glyphs[c]?.[r][col]==='1')for(let a=0;a<2;a++)for(let b=0;b<2;b++)pixel(x+col*2+a,y+r*2+b,[215,226,223]);x+=8;}};
  const triangle=(p0,p1,p2,color,clip)=>{
    const edge=(a,b,p)=>(p[0]-a[0])*(b[1]-a[1])-(p[1]-a[1])*(b[0]-a[0]);
    const sign=Math.sign(edge(p0,p1,p2));if(!sign)return;
    for(let y=Math.max(clip[1],Math.floor(Math.min(p0[1],p1[1],p2[1])));y<=Math.min(clip[3],Math.ceil(Math.max(p0[1],p1[1],p2[1])));y++)
      for(let x=Math.max(clip[0],Math.floor(Math.min(p0[0],p1[0],p2[0])));x<=Math.min(clip[2],Math.ceil(Math.max(p0[0],p1[0],p2[0])));x++)
        if([edge(p0,p1,[x+.5,y+.5]),edge(p1,p2,[x+.5,y+.5]),edge(p2,p0,[x+.5,y+.5])].every(v=>v*sign>=0))pixel(x,y,color);
  };
  const quad=(points,color,clip)=>{triangle(points[0],points[1],points[2],color,clip);triangle(points[0],points[2],points[3],color,clip);};
  const sources=[volumes(before,'visual').boxes,volumes(after,'visual').boxes];
  // Unknown geometry is conspicuous, never presented as measured furniture.
  for(let i=0;i<2;i++)for(const cell of [before,after][i].cells.values())if(cell.state&&!cell.state.air&&!cell.state.model?.known&&!cell.state.outline?.length)
    sources[i].push({box:[...cell.pos,...cell.pos.map(v=>v+1)],cell,unknown:true});
  for(let row=0;row<floors.length;row++)for(let col=0;col<3;col++){
    const floor=floors[row], iso=col===2, x0=col*400,y0=row*300;
    text((col===0?'BEFORE':col===1?'AFTER':'AFTER ISO')+' Y '+floor,x0+12,y0+8);
    const clip=[x0+8,y0+28,x0+391,y0+291];
    const size=before.selection, scale=iso?Math.min(360/(size.x+size.z),240/((size.x+size.z)*.45+4)):Math.min(370/size.x,250/size.z);
    const offsetX=iso?x0+200:x0+200-size.x*scale/2;
    const offsetY=iso?y0+50+3*scale:y0+160-size.z*scale/2;
    const map=p=>iso?[offsetX+(p[0]-p[2]-(size.x-size.z)/2)*scale,offsetY+(p[0]+p[2])*.45*scale-(p[1]-floor)*scale]:[offsetX+p[0]*scale,offsetY+p[2]*scale];
    const boxes=sources[col===0?0:1].filter(v=>v.box[4]>=floor-.05&&v.box[1]<floor+2.5&&v.box[0]<size.x&&v.box[3]>0&&v.box[2]<size.z&&v.box[5]>0)
      .sort((a,b)=>iso?(a.box[0]+a.box[2]+a.box[1])-(b.box[0]+b.box[2]+b.box[1]):a.box[4]-b.box[4]);
    for(const value of boxes){
      const b=value.box.slice();b[1]=Math.max(b[1],floor-.1);b[4]=Math.min(b[4],floor+2.5);
      const state=value.cell.state;
      let color=value.unknown||!state.model?.known?[230,128,45]:value.cell.changed?[209,169,85]:state.block.startsWith('zcraft_')?[85,154,145]:[95,107,114];
      if(!iso&&!state.block.startsWith('zcraft_'))color=color.map(v=>Math.round(v*(.4+.6*Math.min(1,Math.max(0,b[4]-floor)/2.5))));
      const corners=Array.from({length:8},(_,n)=>map([b[n&1?3:0],b[n&2?4:1],b[n&4?5:2]]));
      if(iso){quad([corners[4],corners[5],corners[7],corners[6]],color.map(v=>Math.round(v*.7)),clip);quad([corners[1],corners[5],corners[7],corners[3]],color.map(v=>Math.round(v*.85)),clip);}
      quad([corners[2],corners[3],corners[7],corners[6]],color,clip);
    }
    text(iso?'':'N',x0+380,y0+30);
  }
  const path=join(directory,'geometry.png');await writeFile(path,png(width,height,pixels));
  const metadata={kind:'static geometry projection, NOT a Minecraft screenshot',columns:['before top, north up','after top, north up','after isometric'],
    floors,omitted_floors:allFloors.filter(y=>!floors.includes(y)),cut_height:2.5,colors:{gray:'structure',teal:'existing decor',gold:'changed known models',orange:'unknown model / outline fallback'},
    limitations:['No textures, lighting, dynamic renderers, entities or gameplay','Rotated elements are bounding boxes; approximate dense models may overestimate occupied volume']};
  await writeFile(join(directory,'preview.json'),JSON.stringify(metadata,null,2));
  return {images:[path],metadata};
}
