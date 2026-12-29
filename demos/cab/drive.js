import {clamp} from './route.js';

export class Drive {
  constructor(length) {
    this.length=length;
    this.reset();
  }
  reset() {
    this.distance=this.speed=this.notch=this.force=0;
    this.paused=this.ended=false;
  }
  setNotch(n) {
    if (!this.ended && !this.paused) this.notch=clamp(Math.round(n),-5,5);
  }
  advance(seconds) {
    if (this.ended || this.paused) return;
    // Fixed maximum step keeps response independent of render rate.
    while(seconds>0) {
      const dt=Math.min(1/60,seconds);
      seconds-=dt;
      this.force+=(this.notch/5-this.force)*(1-Math.exp(-dt/.55));
      const traction=this.force>0 ? .88*this.force/(1+.028*this.speed) : 1.22*this.force;
      const next=clamp(this.speed+(traction-.085-.00021*this.speed*this.speed)*dt,0,80/3.6);
      this.distance+=(next+this.speed)*dt/2;
      this.speed=next;
      if(this.distance>=this.length) {
        this.distance=this.length;
        this.speed=this.notch=this.force=0;
        this.ended=true;
        break;
      }
    }
  }
}
