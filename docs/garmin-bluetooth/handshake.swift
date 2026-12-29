import CoreBluetooth
import Foundation
setbuf(stdout, nil)
let mode = CommandLine.arguments[1]
let t0 = Date()
var q0: CBPeripheral?
func log(_ a: Any...) { print(String(format: "%6.2f", Date().timeIntervalSince(t0)), a.map{"\($0)"}.joined(separator: " ")) }
func hex(_ d: Data) -> String { d.map{String(format:"%02x",$0)}.joined(separator: " ") }
let T:[Int]=[0x0000,0xCC01,0xD801,0x1400,0xF001,0x3C00,0x2800,0xE401,0xA001,0x6C00,0x7800,0xB401,0x5000,0x9C01,0x8801,0x4400]
func crc(_ b:[UInt8])->Int{var c=0;for x in b{c=(c>>4)^T[c&15]^T[Int(x&15)];c=(c>>4)^T[c&15]^T[Int(x>>4)]};return c}
func u16(_ v:Int)->[UInt8]{[UInt8(v&255),UInt8(v>>8&255)]}
func msg(_ t:Int,_ p:[UInt8])->[UInt8]{let b=u16(p.count+6)+u16(t)+p;return b+u16(crc(b))}
func cobs(_ d:[UInt8])->[UInt8]{var r:[UInt8]=[0],b:[UInt8]=[];for x in d{if x==0{r.append(UInt8(b.count+1));r+=b;b=[]}else{b.append(x);if b.count==254{r.append(255);r+=b;b=[]}}};r.append(UInt8(b.count+1));r+=b;return r+[0]}
func uncobs(_ b:[UInt8])->[UInt8]{var r:[UInt8]=[],i=0;while i<b.count{let c=Int(b[i]);if i+c>b.count{return[]};r+=b[(i+1)..<(i+c)];i+=c;if c != 255 && i<b.count{r.append(0)}};return r}
class S: NSObject, CBCentralManagerDelegate, CBPeripheralDelegate {
  var m: CBCentralManager!; var p: CBPeripheral?; var tx: CBCharacteristic!; var rx: CBCharacteristic!; var h: UInt8 = 0; var asked=false; var buf:[UInt8]=[]; var all:[CBCharacteristic]=[]
  override init() { super.init(); m = CBCentralManager(delegate: self, queue: nil) }
  func centralManagerDidUpdateState(_ c: CBCentralManager) { if c.state == .poweredOn { log("scan"); c.scanForPeripherals(withServices: [CBUUID(string: "6A4E3E10-667B-11E3-949A-0800200C9A66")]) } }
  func centralManager(_ c: CBCentralManager, didDiscover q: CBPeripheral, advertisementData a: [String: Any], rssi r: NSNumber) { if p != nil {return}; p=q; q0=q; q.delegate=self; c.stopScan(); log("found",q.name ?? "-",r); c.connect(q) }
  func centralManager(_ c: CBCentralManager, didConnect q: CBPeripheral) { log("connected"); q.discoverServices(nil) }
  func centralManager(_ c: CBCentralManager, didFailToConnect q: CBPeripheral, error e: Error?) { log("fail", e as Any); exit(1) }
  func centralManager(_ c: CBCentralManager, didDisconnectPeripheral q: CBPeripheral, error e: Error?) { log("DISCONNECTED", e as Any); exit(0) }
  func peripheral(_ q: CBPeripheral, didDiscoverServices e: Error?) { q.services?.forEach { q.discoverCharacteristics(nil, for: $0) } }
  func peripheral(_ q: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error e: Error?) {
    rx = s.characteristics!.first{$0.uuid.uuidString.hasPrefix("6A4E2810")}; tx = s.characteristics!.first{$0.uuid.uuidString.hasPrefix("6A4E2820")}
    all += s.characteristics!.filter{$0.properties.contains(.read)}
    if !s.uuid.uuidString.hasPrefix("6A4E2800") { return }
    if mode == "read" { for c in s.characteristics! where c.properties.contains(.read) { q.readValue(for: c) } }
    log("notify on"); q.setNotifyValue(true, for: rx) }
  func peripheral(_ q: CBPeripheral, didUpdateNotificationStateFor c: CBCharacteristic, error e: Error?) { log("notify state", c.isNotifying, e as Any); w([0,5,2,0,0,0,0,0,0,0,0,0,0]) }
  func w(_ b:[UInt8]) { log("->", hex(Data(b))); p!.writeValue(Data(b), for: tx, type: .withoutResponse) }
  func send(_ b:[UInt8]) { log("=>", hex(Data(b))); let f=cobs(b); let n=p!.maximumWriteValueLength(for:.withoutResponse)-1; var i=0; while i<f.count { w([h]+f[i..<min(i+n,f.count)]); i+=n } }
  func peripheral(_ q: CBPeripheral, didUpdateValueFor c: CBCharacteristic, error e: Error?) {
    if c.uuid != rx.uuid || e != nil { log("READ",c.uuid,hex(c.value ?? Data()),e as Any); return }
    let d=[UInt8](c.value ?? Data()); log("<-", hex(Data(d)), e as Any? ?? "")
    if d.isEmpty {return}
    if d[0]==0 { if d[1]==6 { w([0,0,2,0,0,0,0,0,0,0,1,0,0]) } else if d[1]==1 { h=d[13]; log("handle",h,"status",d[12],"maxWrite",q.maximumWriteValueLength(for:.withoutResponse)) }; return }
    for x in d.dropFirst() { if x != 0 {buf.append(x)} else if !buf.isEmpty { let r=uncobs(buf); buf=[]; got(r) } }
  }
  func got(_ r:[UInt8]) {
    var t=Int(r[2])|Int(r[3])<<8; if t&0x8000 != 0 {t=(t&255)+5000}; log("<= type",t,hex(Data(r)), String(decoding:r.filter{$0>31&&$0<127},as:UTF8.self))
    if t==5024 { let pf:UInt8 = (Int(r[4])|Int(r[5])<<8)/100==1 ? 1:0; let n:[UInt8]=[7]+Array("Radtour".utf8); send(msg(5000,u16(5024)+[0]+u16(150)+[255,255,255,255,255,255]+u16(7791)+[255,255]+n+n+n+[pf])) }
    else if t==5050 { send(msg(5000,u16(5050)+[0])); var b=[UInt8](repeating:0,count:16); for c in [0,3,5,17,44,76]{b[c>>3]|=1<<(c&7)}; send(msg(5050,[16]+b)); log("HANDSHAKE DONE"); DispatchQueue.main.asyncAfter(deadline:.now()+4){ self.m.cancelPeripheralConnection(q0!) } }
    else if t==5101 { switch mode { case "none": send(msg(5000,u16(5101)+[0,0,r[4],0,0,0,0])); if !asked { asked=true; DispatchQueue.main.asyncAfter(deadline:.now()+12){ log("ask file types"); self.send(msg(5031,[])) }; DispatchQueue.main.asyncAfter(deadline:.now()+20){ log("pair start event"); self.send(msg(5030,[3,0])) } }; case "ko": send(msg(5000,u16(5101)+[0,1,r[4],0,0,0,0])); default: send(msg(5000,u16(5101)+[0,0]+Array(r[4..<9]))) } }
    else if t != 5000 { send(msg(5000,u16(t)+[2])) }
  }
}
let s = S()
RunLoop.main.run(until: Date(timeIntervalSinceNow: 40)); log("end")
