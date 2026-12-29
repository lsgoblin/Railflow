import {project,clamp,mix} from './route.js';

const white=[1,1,1],grey=g=>[g,g,g],steel=[.39,.36,.31],edge=[.78,.76,.68];
class Mesh {
  data=[];
  indices=[];
  vertex(p,u,v,c,m) {
    this.data.push(...p,u,v,...c,m);
    return this.data.length/9-1;
  }
  quad(a,b,c,d,col=white,mat=0,w=1,h=1,offset=0) {
    const i=this.vertex(a,0,offset,col,mat);
    this.vertex(b,w,offset,col,mat);
    this.vertex(c,w,offset+h,col,mat);
    this.vertex(d,0,offset+h,col,mat);
    this.indices.push(i,i+1,i+2,i,i+2,i+3);
  }
  box(f,x,y,width,height,depth,col,mat=0) {
    const l=x-width/2,r=x+width/2,z=depth/2;
    const p=(x,y,z)=>f.at(x,y,z);
    for(const side of [-1,1]) {
      const b=side*z,a=side<0?l:r;
      this.quad(p(l,y,b),p(r,y,b),p(r,y+height,b),p(l,y+height,b),col,mat,width/2,height/2);
      this.quad(p(a,y,-z),p(a,y,z),p(a,y+height,z),p(a,y+height,-z),col.map(v=>v*.76),mat,depth/2,height/2);
    }
    this.quad(p(l,y+height,-z),p(r,y+height,-z),p(r,y+height,z),p(l,y+height,z),col.map(v=>v*1.12),mat,width,depth);
  }
}

function terrain(route,upload) {
  const {frame,dem,section}=route;
  // A higher density strip around the alignment controls the cut through coarse DEM cells.
  const step=8, x0=-3600,z0=-1400,cols=925,rows=460;
  const near=new Float32Array(cols*rows).fill(1e6),station=new Float32Array(near.length);
  const heights=new Float32Array(near.length),wet=new Uint8Array(near.length);
  // Suppress vegetation within the modelled channel, including bends between sampled nodes.
  for(const river of route.rivers) {
    const path=river.points.map(project);
    for(let i=1;i<path.length;i++){
      const [ax,az]=path[i-1], [bx,bz]=path[i];
      const n=Math.ceil(Math.hypot(bx-ax,bz-az)/step);
      const r=river.id===243770192?4:2;
      for(let m=0;m<=n;m++){
        const u=Math.round((mix(ax,bx,m/n)-x0)/step),v=Math.round((mix(az,bz,m/n)-z0)/step);
        if(u<0 || u>=cols || v<0 || v>=rows) continue;
        for(let j=v-r;j<=v+r;j++) for(let a=u-r;a<=u+r;a++) wet[j*cols+a]=1;
      }
    }
  }
  for(let s=-100;s<route.length+240;s+=3) {
    const f=frame(s),u=(f.x-x0)/step,v=(f.z-z0)/step;
    for(let j=Math.floor(v)-7;j<=v+7;j++) for(let i=Math.floor(u)-7;i<=u+7;i++) {
      const k=j*cols+i,d=step*Math.hypot(u-i,v-j);
      if (d<near[k]) {near[k]=d;station[k]=s;}
    }
  }
  for(let j=0;j<rows;j++) for(let i=0;i<cols;i++) {
    const k=j*cols+i,d=near[k];
    let y=dem(x0+i*step,z0+j*step);
    if(d<52) {
      const f=frame(station[k]),w=section(f.s);
      const bed=w.type==='bridge'?Math.min(f.y-4,y-1):f.y-1.4;
      if(w.type==='tunnel' && f.s>w.start+10 && f.s<w.end-10) {
        y=Math.max(y,f.y+12-8*clamp((d-12)/32));
      } else {
        y=mix(bed,y,clamp((d-12)/32));
      }
    }
    heights[k]=y;
  }
  let seed=73;
  const rand=()=>((seed=Math.imul(1664525,seed)+1013904223>>>0)/4294967296);
  function patch(x,z,n,m,size,inside) {
    const tile=inside?60:48;
    for(let row=0;row<m;row+=tile) for(let col=0;col<n;col+=tile) {
      const ground=new Mesh(),plants=new Mesh();
      const end=Math.min(m,row+tile),right=Math.min(n,col+tile),width=right-col+1;
      const region={x:x+(col+right)*size/2,z:z+(row+end)*size/2,radius:tile*size*.72+22};
      for(let j=row;j<=end;j++) for(let i=col;i<=right;i++) {
        const a=x+i*size,b=z+j*size,k=j*cols+i;
        const y=inside ? heights[k] : dem(a,b);
        const id=ground.vertex([a,y,b],inside?near[k]:100,inside?route.grade(station[k]):0,white,5);
        if(j===row || i===col) continue;
        if(!inside && a-size>=x0 && a<=x0+(cols-1)*step && b-size>=z0 && b<=z0+(rows-1)*step) continue;
        ground.indices.push(id,id-1,id-width-1,id,id-width-1,id-width);
        if(!inside || near[k]<15 || wet[k] || rand()>.26 || Math.abs(y-heights[k-1])>9) continue;
        const h=6+rand()*10,w=h*(.65+rand()*.52);
        const base=[a,y-2,b],top=[a,y+h,b];
        const color=[.65+rand()*.42,0,w];
        plants.quad(top,top,base,base,color,6+Math.floor(rand()*4));
      }
      if(ground.indices.length) upload(ground,undefined,undefined,region);
      if(plants.data.length) upload(plants,undefined,undefined,{...region,trees:true});
    }
  }
  patch(-9700,-7000,340,235,56,false);
  patch(x0,z0,cols-1,rows-1,step,true);
  const water=new Mesh();
  for(const river of route.rivers) {
    const path=river.points.map(project);
    let prev;
    path.forEach(([x,z],i)=>{
      const [ax,az]=path[i-1]||path[i],[bx,bz]=path[i+1]||path[i];
      const r=(river.id===243770192?24:8)/Math.hypot(bx-ax,bz-az);
      const y=dem(x,z)+1.3;
      const pair=[-1,1].map(side=>[x+(az-bz)*r*side,y,z+(bx-ax)*r*side]);
      if(prev) water.quad(...prev,pair[1],pair[0],white,10);
      prev=pair;
    });
  }
  upload(water);
  // Low shrubs line the cut on open sections. Leave bridge decks and the clear gauge free.
  const verge=new Mesh();
  for(let s=0;s<route.length;s+=1.1+rand()*1.5) {
    if (section(s).type!=='open') continue;
    const f=frame(s);
    for(const sign of [-1,1]){
      if(rand()>.78) continue;
      const x=sign*(5.2+rand()*5.8),h=1.2+rand()*2.6;
      const base=f.at(x,-2.4),top=f.at(x,h-1.75);
      verge.quad(top,top,base,base,[.64+rand()*.35,0,h*1.35],8);
    }
  }
  upload(verge);
}

const arch=[[-3.45,-1],...Array.from({length:21},(_,i)=>{
  const angle=i*Math.PI/20;
  return [-3.45*Math.cos(angle),3.95+3.45*Math.sin(angle)];
}),[3.45,-1]];

function portal(mesh,f,dir) {
  // Extrude a masonry ring perpendicular to the tangent, then embed it into the cut.
  function vertex([x,y],scale=1,d=0) {
    return f.at(x*scale,3.95+(y-3.95)*scale,d*dir);
  }
  for(let i=1;i<arch.length;i++) {
    const a=arch[i-1],b=arch[i];
    const outer=([x,y],h)=> f.at(x*1.86,y<=3.95?y:9.8,h*dir);
    mesh.quad(vertex(a),vertex(b),vertex(b,1.18,-.13),vertex(a,1.18,-.13),grey(i%2?.8:.95),4);
    mesh.quad(vertex(a,1.18,-.13),vertex(b,1.18,-.13),outer(b,0),outer(a,0),grey(.72),4,1,2);
    mesh.quad(outer(a,0),outer(b,0),outer(b,3),outer(a,3),grey(.53),4);
  }
  for(const sign of [-1,1]) {
    const p=(x,h,d)=>f.at(x*sign,h,d*dir);
    mesh.quad(p(6.4,-2,0),p(6.4,9.8,0),p(23,17,9),p(23,-5,9),white,2,2,2);
    mesh.box(f,sign*5.86,-2,1.2,12.25,1,grey(.91),4);
  }
  // Rock apron seals the small gap between the portal and the first uncut DEM row.
  const edge=(x,h,z)=>f.at(x,h,z*dir);
  mesh.quad(edge(-18,9.5,1),edge(18,9.5,1),edge(23,18,24),edge(-23,18,24),grey(.85),2,3,2);
  mesh.box(f,0,9.65,13.45,.45,1.6,grey(.91),4);
  mesh.box(f,0,8.62,2.8,.77,.5,grey(.35),4);
}

function line(mesh,a,b,l,y,r,h,color,mat=0,u=1,v=1,offset=0) {
  mesh.quad(a.at(l,y),a.at(r,h),b.at(r,h),b.at(l,y),color,mat,u,v,offset);
}

function track(mesh,a,b,way) {
  const len=b.s-a.s,bridge=way.type==='bridge',tunnel=way.type==='tunnel';
  if(tunnel) {
    for(let k=1;k<arch.length;k++) {
      const [x,y]=arch[k-1],[r,h]=arch[k];
      line(mesh,a,b,x,y,r,h,grey(.94),11,Math.hypot(r-x,h-y)/4,len/4,(a.s-way.start)/4);
    }
  }
  line(mesh,a,b,-1.85,-.17,1.85,-.17,white,1,3,len*.81,a.s*.81);
  for(const side of [-1,1]) {
    const x=side*.754;
    line(mesh,a,b,x-.038,0,x+.038,0,edge);
    line(mesh,a,b,x-side*.038,0,x-side*.038,-.16,[.24,.19,.15]);
    line(mesh,a,b,x+side*.038,0,x+side*.038,-.16,steel);
    line(mesh,a,b,x-.088,-.126,x+.088,-.126,[.33,.27,.24]);
    line(mesh,a,b,side*1.85,-.17,side*2.5,-.53,grey(.84),1,.6,len*.81,a.s*.81);
    line(mesh,a,b,side*2.48,-.53,side*3.35,-.53,grey(.82),4,.42,len*.5,a.s*.5);
    if(bridge) {
      line(mesh,a,b,side*3.35,-.52,side*3.35,-2.6,grey(.7),4);
      for (const h of [-.17,.29,.75]) {
        line(mesh,a,b,side*3.25,h,side*3.25,h+.055,steel);
        line(mesh,a,b,side*3.25,h+.055,side*3.32,h+.055,edge);
      }
    } else {
      line(mesh,a,b,side*3.35,-.53,side*5.6,-2.25,grey(.76),2,1,len/4,a.s/4);
    }
  }
  line(mesh,a,b,-.014,5.66,.014,5.66,grey(.16));
  if(!tunnel) line(mesh,a,b,-.018,6.64,.018,6.64,grey(.24));
  if(bridge) line(mesh,a,b,-3.35,-.55,3.35,-.55,grey(.68),4);
}

function mast(mesh,f,side) {
  mesh.box(f,side*2.89,-.54,.36,8.72,.32,grey(.92),4);
  mesh.box(f,side*2.89,-.53,.62,.72,.61,grey(.7),4);
  for(let h=.52;h<7.92;h+=.53) mesh.box(f,side*2.89,h,.16,.28,.336,grey(.26));
  mesh.box(f,side*1.14,6.61,3.54,.089,.085,steel);
  mesh.box(f,side*1.16,5.68,2.4,.068,.085,steel);
  mesh.box(f,side*.24,5.65,.055,.99,.055,steel);
  for(let i=0;i<6;i++) mesh.box(f,side*(2.1+i*.1),6.52,.05,.25,.23,grey(.24));
  mesh.quad(f.at(side*2.84,4.4),f.at(side*2.84,4.52),f.at(side*.45,6.7),f.at(side*.45,6.58),steel);
  mesh.quad(f.at(side*1.8,-.121),f.at(side*1.8,-.121,.32),f.at(-side*1.8,-.121,2.65),f.at(-side*1.8,-.121,2.33),grey(.24));
}

export async function buildScene(route,upload) {
  terrain(route,upload);
  const {frame,section}=route;
  // Keep long structures visible while culling close track fasteners outside the driver's view.
  for(let s=-24;s<route.length+300;s+=96) {
    const mesh=new Mesh(),close=new Mesh();
    let a=frame(s);
    while(a.s<s+96) {
      const way=section(a.s);
      const b=frame(Math.min(s+96,a.s+4,way.end>a.s?way.end:Infinity));
      track(mesh,a,b,way);
      for(let k=Math.ceil(a.s/.61);k*.61<b.s;k++) {
        const f=frame(k*.61);
        close.box(f,0,-.182,2.55,.053,.24,[.94,.92,.86],4);
        for(const x of [-.89,-.62,.62,.89]) {
          close.quad(f.at(x-.052,-.089,-.085),f.at(x+.052,-.089,-.085),
                     f.at(x+.052,-.089,.085),f.at(x-.052,-.089,.085),steel);
        }
      }
      if(way.type==='bridge') {
        for(let k=Math.ceil(a.s/2);k*2<b.s;k++) {
          const f=frame(k*2);
          for(const side of [-1,1]) mesh.box(f,side*3.27,-.54,.067,1.34,.067,steel);
          if(k%14===0) mesh.box(f,0,-55,4,53,2.5,grey(.81),4);
        }
      }
      a=b;
    }
    for(let d=s+12;d<s+96;d+=48) {
      if(section(d).type!=='tunnel' && route.portals.every(p=>Math.abs(p-d)>4)) mast(mesh,frame(d),-1);
    }
    for(const t of route.tunnels) {
      if(t.start>=s && t.start<s+96) portal(mesh,frame(t.start),1);
      if(t.end>=s && t.end<s+96) portal(mesh,frame(t.end),-1);
    }
    upload(mesh,s-1600,s+155);
    upload(close,s-175,s+105);
    if((s+24)%960===0) await new Promise(resolve=>setTimeout(resolve,0));
  }
}
