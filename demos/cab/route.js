export const clamp = (v,lo=0,hi=1) => Math.max(lo, Math.min(v,hi));
export const mix = (a,b,t) => a + (b-a)*t;
const east = 85370, north = 111035;
export const project = ([lon,lat]) => [(lon-115.85)*east,(40.03-lat)*north];

async function tile(x,y) {
  const res = await fetch('native-'+x+'-'+y+'.bin');
  if (!res.ok) throw Error('未找到地形分片 '+x+'-'+y+'，请检查本机 native 地形库');
  const bytes = new Uint8Array(await new Response(res.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer());
  if (bytes.length !== 6796800) throw Error('地形文件格式不符');
  const heights = new Int16Array(720*720);
  for (let i=0;i<heights.length;i++) heights[i] = bytes[i] | (bytes[i+heights.length]<<8);
  return heights;
}

export async function loadRoute() {
  const [data,...tiles] = await Promise.all([fetch('fengsha.json').then(r=>r.json()),
    tile(578,200),tile(579,200),tile(578,199),tile(579,199)]);
  function height(i,j) {
    return tiles[(i>=720?1:0)+(j>=720?2:0)][j%720*720 + i%720];
  }
  function dem(x,z) {
    const u = clamp((.25+x/east)*3600,0,1438), v = clamp((.17+z/north)*3600,0,1438);
    const i=Math.floor(u),j=Math.floor(v);
    return mix(mix(height(i,j),height(i+1,j),u-i),mix(height(i,j+1),height(i+1,j+1),u-i),v-j);
  }
  const points=[], sections=data.ways;
  let length=0;
  for (const way of sections) {
    way.start=length;
    for (const [k,lonlat] of way.points.entries()) {
      const [x,z]=project(lonlat), prev=points.at(-1);
      if (prev) {
        const distance=Math.hypot(x-prev.x,z-prev.z);
        if (k===0 && distance!==0) throw Error('线路不连续');
        if (!distance) continue;
        length+=distance;
      }
      points.push({x,z,s:length});
    }
    way.end=length;
  }
  // Fit a gentle illustrative grade to the open-air DEM samples. Never follow a ridge over a tunnel.
  const grade = s => 268 + .0075*s;
  const section = s => sections.find(w=>w.end>s) || sections.at(-1);
  const tunnels = sections.filter(w=>w.type==='tunnel');
  const portals = tunnels.flatMap(w=>[w.start,w.end]);
  // Cubic Hermite interpolation in metres. Shared tangents avoid a heading step at each OSM node.
  function center(s) {
    let lo=0,hi=points.length-1;
    while(hi-lo>1) {
      const mid=(hi+lo)>>1;
      if (points[mid].s<s) lo=mid; else hi=mid;
    }
    const a=points[lo],b=points[hi],p=points[lo-1]||a,q=points[hi+1]||b;
    const d=b.s-a.s,t=(s-a.s)/d;
    function axis(k) {
      if(t<0 || t>1) return mix(a[k],b[k],t);
      return mix(a[k],b[k],t*t*(3-2*t)) +
        d*t*(1-t)*((1-t)*(b[k]-p[k])/(b.s-p.s)-t*(q[k]-a[k])/(q.s-a.s));
    }
    return [axis('x'),axis('z')];
  }
  function frame(s) {
    const [x,z]=center(s),[u,v]=center(s-2),[i,j]=center(s+2);
    const l=Math.hypot(i-u,j-v),dx=(i-u)/l,dz=(j-v)/l,y=grade(s);
    return {s,x,y,z,dx,dz, at:(side,h=0,f=0)=>[x-dz*side+dx*f,y+h,z+dx*side+dz*f]};
  }
  return {length,section,sections,tunnels,portals,frame,grade,dem,rivers:data.rivers};
}
