import assert from "node:assert";
import * as p from "./garmin-protocol.js";
globalThis.localStorage={m:{},getItem(k){return this.m[k]??null},setItem(k,v){this.m[k]=v}};
for (let n=0;n<1200;n+=7) for (const f of [()=>1+Math.random()*255|0,()=>Math.random()*3|0]) {
  const d=Uint8Array.from({length:n+1},f); let out; const r=p.createFrameReader(x=>out=x); const e=p.encodeFrame(d);
  assert(!e.slice(1,-1).includes(0)); for(let i=0;i<e.length;i+=19) r(e.subarray(i,i+19)); assert.deepEqual(out,d);
}
console.log("frames ok");
// simulated Edge
const {sendCourse}=await import("./garmin-device.js");
async function run(multi, fileSize){
 let got=[],offs=0,types=[],lis={}; const rx={uuid:multi?"6a4e2810-667b-11e3-949a-0800200c9a66":"6a4ecd28-667b-11e3-949a-0800200c9a66",
  addEventListener(_,f){this.f=f},removeEventListener(){},async startNotifications(){ if(!multi) setTimeout(hello,5)}};
 const notify=b=>{for(let i=0;i<b.length;i+=multi?99:100){const c=b.subarray(i,i+(multi?99:100));const v=Uint8Array.from(multi?[7,...c]:c);rx.f({target:{value:new DataView(v.buffer)}})}};
 const raw=v=>rx.f({target:{value:new DataView(Uint8Array.from(v).buffer)}});
 const u16=v=>[v&255,v>>8&255],u32=v=>[...u16(v),...u16(v>>>16)];
 const hello=()=>notify(p.encodeFrame(p.message(5024,u16(150),u16(3121),u32(1),u16(975),u16(375),[1,65],[1,66],[1,67])));
 const read=p.createFrameReader(b=>{const m=p.parse(b);assert(m,"crc");types.push(m.type);const o=m.body;
  if(m.type===5000&&o.getUint16(0,true)===5024) notify(p.encodeFrame(p.message(5050,[1,9])));
  if(m.type===5005){assert.equal(o.getUint32(0,true),fileSize);notify(p.encodeFrame(p.message(5000,u16(5005),[0,0],u16(33),[128,6],u16(1))))}
  if(m.type===5003){assert.equal(o.getUint16(0,true),33);notify(p.encodeFrame(p.message(5000,u16(5003),[0,0],u32(0),u32(9e5),u16(0))))}
  if(m.type===5004){assert.equal(o.getUint32(3,true),offs);const part=new Uint8Array(o.buffer,o.byteOffset+7,o.byteLength-7);got.push(...part);offs+=part.length;assert.equal(p.crc16(got),o.getUint16(1,true));notify(p.encodeFrame(p.message(5000,u16(5004),[0,0],u32(offs))))}});
 let busy=false;
 const tx={uuid:multi?"6a4e2820-667b-11e3-949a-0800200c9a66":"6a4e4c80-667b-11e3-949a-0800200c9a66",properties:{writeWithoutResponse:true},async writeValueWithoutResponse(b){assert(!busy);busy=true;await 0;busy=false;assert(b.length<=100);
  if(!multi) return read(b); if(b[0]===0){ if(b[1]===5) setTimeout(()=>raw([0,6,2,0,0,0,0,0,0,0,0,0,0])); else {raw([0,1,2,0,0,0,0,0,0,0,1,0,0,7,0]);setTimeout(hello)}} else {assert.equal(b[0],7);read(b.subarray(1))}}};
 const svc={uuid:multi?"6a4e2800-667b-11e3-949a-0800200c9a66":"6a4e2401-667b-11e3-949a-0800200c9a66",async getCharacteristics(){return[rx,tx]}};
 const dev={addEventListener(){},removeEventListener(){},gatt:{async connect(){return{async getPrimaryServices(){return[svc]}}},disconnect(){}}};
 const file=Uint8Array.from({length:fileSize},(_,i)=>i*7); let last; await sendCourse(dev,file,x=>last=x);
 assert.deepEqual(Uint8Array.from(got),file); assert.equal(last,1); console.log("upload ok",multi,types.filter(t=>t!==5004).join());
}
console.debug=()=>{};
await run(true,5000); await run(false,20001);
