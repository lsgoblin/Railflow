// Positions in a local east/up/south frame. Materials share two texture atlases.
const vertex = `#version 300 es
in vec3 pos;
in vec2 tex;
in vec3 tint;
in float kind;
uniform vec3 eye;
uniform vec2 forward;
uniform vec2 lens;
uniform float pitch;
out vec3 rgb;
out vec2 uv;
out vec3 world;
out float depth;
flat out int mat;
void main(){
  mat=int(kind);
  world=pos;
  vec2 right=vec2(-forward.y, forward.x);
  if(mat>=6 && mat<=9) world.xz+=right*(tex.x-.5)*tint.b;
  vec3 p=world-eye;
  depth=dot(p.xz,forward);
  float h=p.y-pitch*depth;
  float z=depth+pitch*p.y;
  gl_Position=vec4(dot(p.xz,right)*lens.x,h*lens.y,z*1.00005-.4,z);
  rgb=mat>=6 && mat<=9 ? vec3(tint.r) : tint;
  uv=tex;
}`;

const fragment = `#version 300 es
precision highp float;
in vec3 rgb;
in vec2 uv;
in vec3 world;
in float depth;
flat in int mat;
uniform sampler2D ground;
uniform sampler2D trees;
uniform vec3 eye;
uniform float darkness;
uniform float exitDistance;
uniform float entryDistance;
out vec4 pixel;
vec3 surface(vec2 p,vec2 cell){
  return textureGrad(ground,cell*.5+.004+.492*fract(p),.492*dFdx(p),.492*dFdy(p)).rgb;
}
void main(){
  vec3 c=rgb;
  if(mat==1) c*=surface(uv,vec2(0));
  if(mat==2) c*=surface(uv,vec2(1,0));
  if(mat==3) c*=surface(uv,vec2(0,1));
  if(mat==4) c*=surface(uv,vec2(1,1));
  if(mat==5){
    // The rising triangles at each tunnel cut must leave the rail envelope clear.
    if(uv.x<10. && world.y>uv.y-.65 && world.y<uv.y+8.2) discard;
    vec3 n=normalize(cross(dFdx(world),dFdy(world)));
    n*=sign(n.y);
    float sun=max(.0,dot(n,normalize(vec3(-.55,.8,-.35))));
    vec3 forest=surface(world.xz/144.,vec2(0,1));
    vec3 closeup=surface(world.xz/13.,vec2(0,1));
    vec3 grit=surface(world.xz/5.,vec2(0,0));
    closeup=mix(closeup,grit*vec3(.83,.86,.57),.65*(1.-smoothstep(5.,24.,uv.x)));
    vec3 cliff=surface(vec2((world.x+world.z)*.052,-world.y*.065),vec2(1,0));
    c=mix(cliff,mix(closeup,forest,smoothstep(20.,500.,depth)),smoothstep(.45,.84,n.y));
    c=(c*vec3(.91,.94,.87)+vec3(.065,.073,.064))*(.57+.61*sun);
  }
  if(mat>=6 && mat<=9){
    int i=mat-6;
    vec4 tree=texture(trees,vec2(i%2,i/2)*.5+uv*.5);
    if(tree.a<.48) discard;
    c*=tree.rgb;
  }
  if(mat==10){
    float ripple=sin(world.x*2.8+sin(world.z*1.8)+sin(world.z*4.4));
    vec2 p=world.xz+vec2(.6*ripple,0.);
    vec3 reflection=surface(p/85.,vec2(0,1));
    float edge=min(uv.x,1.-uv.x)+.12*(reflection.g-.38);
    vec3 river=mix(vec3(.14,.31,.31),vec3(.43,.60,.65),smoothstep(0.,400.,depth));
    river+=.04*ripple+.21*(reflection-.38);
    c=mix(surface(p/13.,vec2(0,0))*.89,river,smoothstep(.005,.1,edge));
  }
  if(mat==11) c*=surface(uv,vec2(1,1))*(.15+.64*min(1.,abs(uv.y)*.12));

  float lamp=1.-smoothstep(12.,94.,depth);
  float shade=mix(.13+.55*lamp,1.,exp(-darkness*5.));
  if(mat==11) shade=.24+.67*lamp;
  if(entryDistance>=0. && (mat==0 || mat==1 || mat==4))
    shade=mix(shade,.17+.59*lamp,smoothstep(entryDistance+1.,entryDistance+12.,depth));
  if(exitDistance>0.) shade=mix(shade,1.+.56*darkness,smoothstep(exitDistance-3.,exitDistance+4.,depth));
  c*=shade;
  float fog=1.-exp(-max(0.,depth-35.)*.00052);
  c=mix(c,vec3(.70,.814,.924),fog*(1.-darkness));
  pixel=vec4(c,1.);
}`;

const skyVert=`#version 300 es
out vec2 v;
void main(){
 v=vec2(gl_VertexID==1?3.:-1.,gl_VertexID==2?3.:-1.);
 gl_Position=vec4(v,1.,1.);
}`;
const skyFrag=`#version 300 es
precision highp float;
in vec2 v;
uniform vec2 forward;
uniform vec2 lens;
out vec4 pixel;
float hash(vec2 p){return fract(sin(dot(p,vec2(35.71,91.13)))*4375.185);}
float noise(vec2 p){
 vec2 q=floor(p),t=fract(p); t=t*t*(3.-2.*t);
 return mix(mix(hash(q),hash(q+vec2(1,0)),t.x),mix(hash(q+vec2(0,1)),hash(q+1.),t.x),t.y);
}
void main(){
 vec2 d=forward+vec2(-forward.y,forward.x)*v.x/lens.x;
 float h=max(.01,v.y/lens.y/length(d)-.046);
 vec3 sky=mix(vec3(.846,.907,.973),vec3(.19,.5,.82),smoothstep(0.,.55,h));
 vec2 p=normalize(d)*1.8/(h+.08);
 float cloud=noise(p)*.56+noise(2.4*p)*.25+noise(5.1*p)*.12+noise(11.*p)*.07;
 pixel=vec4(mix(sky,vec3(1.),smoothstep(.52,.75,cloud)*.91),1);
}`;

function program(gl,vert,frag) {
  const p=gl.createProgram();
  for(const [type,source] of [[gl.VERTEX_SHADER,vert],[gl.FRAGMENT_SHADER,frag]]) {
    const shader=gl.createShader(type);
    gl.shaderSource(shader,source);
    gl.compileShader(shader);
    if (!gl.getShaderParameter(shader,gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(shader));
    gl.attachShader(p,shader);
    gl.deleteShader(shader);
  }
  gl.linkProgram(p);
  if (!gl.getProgramParameter(p,gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(p));
  return p;
}

export async function renderer(canvas) {
  const gl=canvas.getContext('webgl2',{antialias:true,alpha:false});
  if(!gl) throw Error('需要支持 WebGL 2 的浏览器，请启用硬件加速后刷新');
  const main=program(gl,vertex,fragment), sky=program(gl,skyVert,skyFrag);
  gl.useProgram(main);
  await Promise.all(['ground','trees'].map(async (key,i)=>{
    const img=new Image();
    img.src=key+'.png';
    await img.decode();
    gl.activeTexture(gl.TEXTURE0+i);
    gl.bindTexture(gl.TEXTURE_2D,gl.createTexture());
    gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,img);
    gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR_MIPMAP_LINEAR);
    gl.generateMipmap(gl.TEXTURE_2D);
    gl.uniform1i(gl.getUniformLocation(main,key),i);
  }));
  const batches=[];
  function upload(mesh,from=-Infinity,to=Infinity,region=null) {
    const vao=gl.createVertexArray();
    gl.bindVertexArray(vao);
    gl.bindBuffer(gl.ARRAY_BUFFER,gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER,new Float32Array(mesh.data),gl.STATIC_DRAW);
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,gl.createBuffer());
    gl.bufferData(gl.ELEMENT_ARRAY_BUFFER,new Uint32Array(mesh.indices),gl.STATIC_DRAW);
    for (const [name,size,offset] of [['pos',3,0],['tex',2,3],['tint',3,5],['kind',1,8]]) {
      const a=gl.getAttribLocation(main,name);
      gl.enableVertexAttribArray(a);
      gl.vertexAttribPointer(a,size,gl.FLOAT,false,36,offset*4);
    }
    batches.push({vao,from,to,region,count:mesh.indices.length});
    gl.bindVertexArray(null);
  }
  const uniform=(p,name)=>gl.getUniformLocation(p,name);
  function draw(frame,darkness,exitDistance,entryDistance=-1) {
    const scale=Math.min(window.devicePixelRatio,1920/canvas.clientWidth,1080/canvas.clientHeight);
    const w=Math.round(canvas.clientWidth*scale),h=Math.round(canvas.clientHeight*scale);
    if(canvas.width!==w || canvas.height!==h){ canvas.width=w;canvas.height=h; }
    gl.viewport(0,0,w,h);
    gl.clear(gl.DEPTH_BUFFER_BIT);
    gl.disable(gl.DEPTH_TEST);
    const horizontal=Math.min(1.34,2.15*h/w);
    for (const p of [sky,main]) {
      gl.useProgram(p);
      gl.uniform2f(uniform(p,'forward'),frame.dx,frame.dz);
      gl.uniform2f(uniform(p,'lens'),horizontal,horizontal*w/h);
      if(p===sky) gl.drawArrays(gl.TRIANGLES,0,3);
    }
    gl.enable(gl.DEPTH_TEST);
    gl.uniform3fv(uniform(main,'eye'),frame.at(-.38,3.45));
    gl.uniform1f(uniform(main,'pitch'),-.058);
    gl.uniform1f(uniform(main,'darkness'),darkness);
    gl.uniform1f(uniform(main,'exitDistance'),exitDistance);
    gl.uniform1f(uniform(main,'entryDistance'),entryDistance);
    for(const b of batches) {
      if(b.region){
        const {x,z,radius,trees}=b.region;
        const dx=x-frame.x,dz=z-frame.z;
        const ahead=dx*frame.dx+dz*frame.dz;
        if(ahead < -radius || (trees && ahead>1300+radius)) continue;
        const side=Math.abs(dz*frame.dx-dx*frame.dz);
        if(side*horizontal>ahead+radius*Math.hypot(1,horizontal)+60) continue;
      }
      if(frame.s<b.from || frame.s>b.to) continue;
      gl.bindVertexArray(b.vao);
      gl.drawElements(gl.TRIANGLES,b.count,gl.UNSIGNED_INT,0);
    }
    gl.bindVertexArray(null);
  }
  return {upload,draw,lost:()=>gl.isContextLost()};
}
