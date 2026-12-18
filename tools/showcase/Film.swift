// B-612 short film. Run from the repository root. stdout carries BGRA frames.
// All titles are typeset on the Mac. No fonts or rasterized UI are fetched.
import AppKit
import CoreText
import ImageIO

let root = URL(fileURLWithPath:FileManager.default.currentDirectoryPath)
let work = root.appendingPathComponent("app/build/showcase-work")
let qa = root.appendingPathComponent("app/build/validation")
let worlds = root.appendingPathComponent("app/build/lookdev/worlds")
let width = 1920, height = 1080
let rgb = CGColorSpace(name:CGColorSpace.sRGB)!
let bytes = width * height * 4
let opts = CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
let bitmap = CGContext(data:nil,width:width,height:height,bitsPerComponent:8,bytesPerRow:width*4,
                       space:rgb,bitmapInfo:opts)!
let cg = bitmap
let proof = CommandLine.arguments.contains("--proof")
let pi = Double.pi
let w=Double(width), h=Double(height)
func point(_ x:Double,_ y:Double)->CGPoint {CGPoint(x:x,y:h-y)}
func rect(_ x:Double,_ y:Double,_ dx:Double,_ dy:Double)->CGRect {CGRect(x:x,y:h-y-dy,width:dx,height:dy)}
func ink(_ hex:Int,_ alpha:Double=1)->CGColor {
    CGColor(colorSpace:rgb,components:[Double((hex>>16)&255)/255,Double((hex>>8)&255)/255,Double(hex&255)/255,alpha])!
}
let dark = 0x060b13, cream = 0xfff4dd, copper = 0xf0bb79, white = 0xfffdf5
let smoke = 0xc0ccc8
let roman = "Baskerville", italic = "Baskerville-Italic"
let song = "STSongti-SC-Regular", bold = "STSongti-SC-Bold"
let sans = "PingFangSC-Regular", mono = "Menlo-Regular", latin = "AvenirNext-Medium"
func ramp(_ x:Double)->Double {let t=min(1,max(0,x));return t*t*(3-2*t)}
func ease(_ x:Double)->Double {1-pow(1-min(1,max(0,x)),3)}
func group(_ a:Double=1,_ draw:()->Void) {
    if a<=0 {return}
    cg.saveGState();cg.setAlpha(min(a,1));draw();cg.restoreGState()
}
@discardableResult func label(_ s:String,_ x:Double,_ y:Double,_ f:String,_ size:Double,_ hex:Int=cream,
                              _ gap:Double=0,_ a:Double=1,_ alignment:Double=0)->Double {
    let font=CTFontCreateWithName(f as CFString,size,nil)
    let keys:[NSAttributedString.Key:Any]=[.font:font,.kern:gap,.foregroundColor:ink(hex,a)]
    let line=CTLineCreateWithAttributedString(NSAttributedString(string:s,attributes:keys))
    let length=CTLineGetTypographicBounds(line,nil,nil,nil)
    cg.textMatrix = .identity
    cg.textPosition=point(x-alignment*length,y)
    CTLineDraw(line,cg)
    return length
}
func fill(_ color:Int,_ opacity:Double=1,_ area:CGRect=rect(0,0,w,h)) {
    cg.setFillColor(ink(color,opacity));cg.fill(area)
}
func rule(_ x:Double,_ y:Double,_ x1:Double,_ y1:Double,_ color:Int,_ alpha:Double=1,_ thickness:Double=1) {
    cg.setStrokeColor(ink(color,alpha));cg.setLineWidth(thickness)
    cg.move(to:point(x,y));cg.addLine(to:point(x1,y1));cg.strokePath()
}
func dot(_ x:Double,_ y:Double,_ r:Double,_ color:Int,_ a:Double=1) {
    cg.setFillColor(ink(color,a));cg.fillEllipse(in:rect(x-r,y-r,2*r,2*r))
}
func ring(_ x:Double,_ y:Double,_ r:Double,_ tint:Int,_ a:Double,_ weight:Double=1) {
    cg.setLineWidth(weight);cg.setStrokeColor(ink(tint,a));cg.strokeEllipse(in:rect(x-r,y-r,2*r,2*r))
}
func shade(_ x0:Double,_ y0:Double,_ x1:Double,_ y1:Double,_ c:Int,_ a:Double,_ b:Double=0) {
    let gradient=CGGradient(colorsSpace:rgb,colors:[ink(c,a),ink(c,b)] as CFArray,locations:[0,1])!
    cg.drawLinearGradient(gradient,start:point(x0,y0),end:point(x1,y1),
                          options:[.drawsBeforeStartLocation,.drawsAfterEndLocation])
}
func glow(_ x:Double,_ y:Double,_ radius:Double,_ c:Int,_ a:Double) {
    let grad=CGGradient(colorsSpace:rgb,colors:[ink(c,a),ink(c,a*0.38),ink(c,0)] as CFArray,locations:[0,0.47,1])!
    cg.drawRadialGradient(grad,startCenter:point(x,y),startRadius:0,endCenter:point(x,y),endRadius:radius,options:[])
}
var stills:[String:CGImage]=[:]
func image(_ file:URL,_ cache:Bool=true)->CGImage {
    if cache,let pic=stills[file.path]{return pic}
    guard let stream=CGImageSourceCreateWithURL(file as CFURL,nil),
          let pic=CGImageSourceCreateImageAtIndex(stream,0,[kCGImageSourceShouldCacheImmediately:true] as CFDictionary)
    else {fatalError("Unavailable plate \(file.path)")}
    if cache{stills[file.path]=pic}
    return pic
}
func full(_ im:CGImage,_ zoom:Double=1,_ ax:Double=0.5,_ ay:Double=0.5) {
    let k=max(w/Double(im.width),h/Double(im.height))*zoom
    let dx=Double(im.width)*k, dy=Double(im.height)*k
    cg.draw(im,in:rect((w-dx)*ax,(h-dy)*ay,dx,dy))
}
func frame(_ name:String,_ index:Int)->CGImage {
    image(work.appendingPathComponent(String(format:"footage/%@/%04d.jpg", name,index)),false)
}
func mini(_ name:String,_ index:Int)->CGImage {
    let f=work.appendingPathComponent(String(format:"portraits/%@/%04d.jpg",name,index+1))
    if proof && !FileManager.default.fileExists(atPath:f.path){
        return image(work.appendingPathComponent("portraits/"+name+".jpg"))
    }
    return image(f,false)
}
func star(_ x:Double,_ y:Double,_ r:Double,_ a:Double=1) {
    cg.setFillColor(ink(copper,a))
    for j in 0..<8 {
        let theta=Double(j)*pi/4, k=j%2==0 ? r : r*0.23
        let p=point(x+k*cos(theta),y+k*sin(theta))
        if j==0{cg.move(to:p)}else{cg.addLine(to:p)}
    }
    cg.closePath();cg.fillPath()
}
func planetarium(_ seconds:Double) {
    fill(dark)
    let tt=seconds*0.8
    glow(1280,518,1090,0x164771,0.24)
    for i in 0..<720 {
        let j=Double(i)
        let x=(j*171.9281+j*j*13.427+tt*(1+j.truncatingRemainder(dividingBy:3))).truncatingRemainder(dividingBy:1920)
        let y=(j*j*25.773+j*411.77+123.44).truncatingRemainder(dividingBy:1080)
        let bright=i%19==0
        dot(x,y,bright ? 1.45 : 0.8, i%4==0 ? copper:0xacccfb, (bright ? 0.68:0.26)+0.11*sin(j+tt))
    }
}
func marker(_ what:String,_ x:Double=102,_ y:Double=98,_ c:Int=copper) {
    star(x+9,y-9,11)
    label(what,x+37,y,sans,23,c,2.6)
}
func source(_ s:String,_ bright:Bool=false) {
    let c=bright ? dark:cream
    group {
        cg.setShadow(offset:CGSize(width:0,height:-1),blur:8,color:ink(dark,0.90))
        label(s,1814,93,sans,22,c,1.5,0.98,1)
    }
}
func logo(_ x:Double,_ y:Double,_ k:Double) {
    let dx=label("B-612",x,y,roman,164*k,cream,-4*k)
    label("信号",x+dx+23*k,y-1*k,song,108*k,white,6*k)
    label("ECHOES OF B-612",x+7*k,y+66*k,latin,26*k,copper,10*k)
}
func title(_ f:Int,_ close:Bool) {
    let t=Double(f)/(close ? 159:79)
    let picture=image(work.appendingPathComponent("cover.png"))
    full(picture,1.044+(close ? -0.036*t : 0.028*t),0.62,0.44)
    shade(0,0,996,0,0x020815,0.53)
    shade(0,1080,0,838,dark,0.68)
    let y=524.0+10*(1-ease(t*4))
    group(close ? ramp(t*6) : 1.0){
        let x=126.0
        star(x+13,314,14)
        rule(x+45,314,x+112,314,copper,0.72,1.4)
        label("PICO OS 6    /    原生空间探索游戏",x+135,323,sans,24,copper,2.2)
        logo(x,y,1.09)
        label(close ? "当六颗星一起响起，航行还可以继续。" : "驾驶沙漠号，去听六颗星的声音。",x+6,706,song,37,cream,2)
    }
    if close {
        label("PICO 模拟器录屏  ×  游戏模型渲染",132,995,sans,23,cream,1,0.80)
        label("游戏原声分轨  /  立体声混音",1790,995,sans,23,cream,1,0.80,1)
        fill(0x03050a,ramp((t-0.83)/0.17))
    } else {
        label("游戏模型渲染",1790,995,sans,21,cream,1.6,0.84,1)
        fill(dark,0.36*(1-ramp(t*9)))
    }
}
func cameraNote(_ line:String,_ phase:String,_ alpha:Double,_ yy:Double=931) {
    shade(0,1080,0,yy-190,0x01040a,alpha*0.84)
    group(alpha) {
        let x=101.0
        star(x+11,yy-63,12)
        label(phase,x+42,yy-54,sans,23,copper,3.3)
        label(line,x,yy+32,song,54,cream,3)
    }
}
func departure(_ i:Int) {
    let t=Double(i)/320
    let aim=0.11+0.81*ramp((t-0.18)/0.26)-0.14*ramp((t-0.7)/0.30)
    full(frame("pier",i),1,0.5,aim)
    shade(0,0,0,180,dark,0.65)
    source("PICO 模拟器录屏")
    if i<144 {
        cameraNote("走进光束，直达驾驶位。","01   /   牵引登船",ramp(Double(i)/14)*ramp(Double(144-i)/17))
    } else {
        let x=Double(i-144)
        let a=ramp(x/14)*ramp((175-x)/13)
        shade(0,0,1130,0,dark,a*0.70)
        group(a){
            marker("02   /   全景座舱",104,181)
            label("松开手，",100,287,song,64,cream,3)
            label("惯性带你继续飞。",100,374,song,64,cream,3)
        }
    }
}
func navigate(_ i:Int) {
    let t=Double(i)/240
    planetarium(t*8)
    cg.draw(frame("orbit",i),in:rect(838,0,1083,1080))
    shade(838,0,1010,0,dark,1.0)
    shade(0,0,0,143,dark,0.50)
    marker("03   /   自动驾驶")
    source("PICO 模拟器录屏  ·  2 倍速")
    label("追上 B-612",109,312,song,90,cream,0)
    label("目标也在绕着太阳飞。",112,390,sans,34,smoke,1)
    let names=["校准航向","持续加速","反推制动"]
    // 2x cut of the recorded hand-off to thrust and reverse burn.
    let marks=[0,53,135]
    let stage=i<marks[1] ? 0 : (i<marks[2] ? 1:2)
    rule(153,526,153,763,cream,0.24,1.5)
    for j in 0..<3 {
        let y=526+Double(j)*118
        let color=j<=stage ? copper:smoke
        let alpha=j==stage ? 1.0 : (j<stage ? 0.7:0.52)
        dot(153,y,14,dark);ring(153,y,13,color,alpha,1.5)
        if j<=stage{dot(153,y,6,copper,alpha)}
        if j==stage {ring(153,y,24+2*sin(t*20),copper,0.3,1)}
        label("0"+String(j+1),204,y+9,mono,24,color,2,alpha)
        label(names[j],283,y+15,sans,42,j==stage ? cream:smoke,3,alpha)
    }
    let a=ramp((Double(i)-174)/17)
    group(a){
        rule(110,892,658,892,copper,0.58)
        label("速度匹配后，接管降落。",112,962,song,38,cream,1.3)
    }
}
func landing(_ i:Int) {
    let t=Double(i)/160
    full(frame("descent",i),1,0.5,1.0)
    shade(0,0,0,165,dark,0.58)
    source("PICO 模拟器录屏  ·  1.5 倍速")
    let a = ramp(t*11)*ramp((1-t)*9)
    group(a) {
        shade(0,0,845,0,dark,0.44)
        marker("04   /   着陆探索",104,183)
        label("开舱，踏上玫瑰星。",101,281,song,59,cream,1.0)
    }
}
func rose(_ i:Int) {
    let t=Double(i)/159
    full(image(worlds.appendingPathComponent("PlanetRose_surface.png")),1.01+t*0.096,0.61,0.43)
    shade(0,0,0,148,dark,0.45)
    source("游戏模型渲染")
    cameraNote("玫瑰的信号，是一段八音盒旋律。","B-612   /   玫瑰星露",ramp(t*8)*ramp((1-t)*9))
}

let planets=["Rose","Home","Twilight","Ring","Well","Ridge"]
let names=["玫瑰星","撒哈拉母星","点灯人星","碎星环","麦田与深井","苍蓝观测星"]
let titles=["玫瑰星露","启航星火","黄昏灯芯","星尘韵律","狐狸星铃","远航坐标"]
let voices=["八音盒主旋律","弦乐铺底","口琴应答","竖琴琶音","木吉他指弹","大提琴低音"]
let palette=[0xff977d,0xffc481,0xffbd5d,0xfce2ad,0xa4e4cd,0x9bd8ff]
let peaks=try! JSONDecoder().decode([String:[Int]].self,from:Data(contentsOf:work.appendingPathComponent("peaks.json")))
func spectrum(_ i:Int) {
    let j=i/80, k=i%80
    let phase=Double(i)/480, a=Double(k)/80
    planetarium(Double(i)/30)
    let color=palette[j]
    glow(1367,540,741,color,0.095)
    ring(1372,535,401,color,0.18,1.3)
    ring(1372,535,422,color,0.22,1.5)
    for m in 0..<96 {
        let t=Double(m)*2*pi/96
        let radius:Double=(m%8==0) ? 439:431
        rule(1372+cos(t)*426,535+sin(t)*426,1372+cos(t)*radius,535+sin(t)*radius,color,0.40)
    }
    let angle=2*pi*phase-pi/2
    let px=1372+422*cos(angle), py=535+422*sin(angle)
    glow(px,py,41,color,0.42);dot(px,py,6,cream)
    let size = j==3 ? 917.0 : 1024.0
    group {
        cg.setBlendMode(.screen)
        cg.draw(mini(planets[j],k),in:rect(1372-size/2,535-size/2,size,size))
    }
    marker("05   /   每过一小节，加入一颗星")
    source("游戏模型渲染  ·  原声分轨")
    label("0\(j+1)  /  06",105,256,mono,28,color,3.5)
    let shift=14*(1-ease(a*5))
    label(names[j],99+shift,390,song,93,cream,1.8)
    label(titles[j]+"   /   "+voices[j],108,478,sans,36,color,2)
    let x0=110.0, y0=596.0, pitch=49.0, ww=597.0
    for p in 0..<6 {
        let values=peaks[planets[p].lowercased()]!
        let y=y0+pitch*Double(p)
        let on=p<=j
        label("0\(p+1)",x0,y+7,mono,19,palette[p],1.3,on ? 0.97:0.48)
        if !on {
            rule(x0+64,y,x0+64+ww,y,0x7c90a2,0.33)
            continue
        }
        for n in 0..<96 {
            let v=Double(max(values[2*n],values[2*n+1]))/255
            let half=v*17+1.2
            let x=x0+64+Double(n)*ww/96
            let op:Double=(Double(n)/96<phase) ? 0.89:0.46
            rule(x,y-half,x,y+half,palette[p],op,3.0)
        }
    }
    rule(x0+64+phase*ww,y0-26,x0+64+phase*ww,y0+pitch*5+24,cream,0.78,1.7)
    let chord=["Fmaj9","G6","Em7","Am9","Fmaj9","Gsus4 → G"][j]
    label("90 BPM   /   4/4      ·      "+chord,x0,963,mono,22,smoke,0.9)
}
func secrets(_ i:Int) {
    let station=i<80, t=Double(i%80)/80
    let im=station ? image(qa.appendingPathComponent("m4-sun44.png")):image(worlds.appendingPathComponent("PlanetShadow_surface.png"))
    full(im,1.1 + t*0.05,0.43,station ? 0.55 : 0.5)
    shade(0,0,0,175,dark,0.54)
    shade(0,0,1000,0,dark,station ? 0.73:0.52)
    source(station ? "PICO 模拟器截帧" : "游戏模型渲染")
    let intro=12*(1-ease(t*4))
    let y=station ? 416.0:218.0
    marker(station ? "隐藏航点   /   近太阳轨道":"隐藏航点   /   苍蓝星的本影",100,y)
    label(station ? "第 44 次日落站":"暗影星 B-613",96+intro,y+113,song,78,white,2)
    if station {label("手动靠泊，去听露台上的留声机。",104,y+187,sans,33,cream,1.3)}
    else {label("跟着金色围巾，找到藏在暗处的电台。",101,y+187,sans,33,cream,1.3)}
}
func returning(_ i:Int) {
    full(frame("end",i),1,0.5,0.45)
    shade(0,0,0,154,dark,0.5)
    marker("06   /   星海合鸣")
    source("PICO 模拟器录屏")
    // The game's own line is visible in the centre; leave it clear.
}
func draw(_ i:Int) {
    cg.interpolationQuality = .high
    cg.setShouldAntialias(true)
    cg.setShouldSmoothFonts(true)
    fill(dark)
    switch i {
    case ..<80: title(i,false)
    case 80..<400: departure(i-80)
    case 400..<640: navigate(i-400)
    case 640..<800: landing(i-640)
    case 800..<960: rose(i-800)
    case 960..<1440: spectrum(i-960)
    case 1440..<1600: secrets(i-1440)
    case 1600..<1760: returning(i-1600)
    default: title(i-1760,true)
    }
    // Brief dips on the large changes of visual orientation. The music is continuous.
    for cut in [80,400,640,800,960,1440,1600,1760] {
        let n=abs(i-cut)
        if n<7 {fill(dark,0.54*ramp(1-Double(n)/7))}
    }
}
func export(_ i:Int) {
    draw(i)
    if proof {
        let dest=work.appendingPathComponent(String(format:"proof-%04d.jpg",i))
        let file=CGImageDestinationCreateWithURL(dest as CFURL,"public.jpeg" as CFString,1,nil)!
        CGImageDestinationAddImage(file,cg.makeImage()!,[kCGImageDestinationLossyCompressionQuality:0.92] as CFDictionary)
        precondition(CGImageDestinationFinalize(file))
    } else {
        let data=Data(bytesNoCopy:cg.data!,count:bytes,deallocator:.none)
        FileHandle.standardOutput.write(data)
    }
}
if proof {
    for i in CommandLine.arguments.dropFirst().compactMap({Int($0)}) {
        autoreleasepool {export(i)}
    }
} else {
    for i in 0..<1920 {
        autoreleasepool {export(i)}
        if i%80==79 {FileHandle.standardError.write(Data("Render \(i+1)/1920\n".utf8))}
    }
}
