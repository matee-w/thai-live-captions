// Draws the app icon (same design as the Android adaptive icon: speech bubble with caption lines,
// the short green line is the live text) as a 1024 px PNG.   swift scripts/make-icon.swift <out.png>
import AppKit

let size = 1024.0
// The Android drawable is 108 units with the visible area 18…90; map that area to the full icon.
let k = size / 72.0
func p(_ x: Double, _ y: Double) -> CGPoint { CGPoint(x: (x - 18) * k, y: size - (y - 18) * k) }
func rgb(_ h: UInt32) -> CGColor { CGColor(srgbRed: CGFloat((h >> 16) & 255) / 255, green: CGFloat((h >> 8) & 255) / 255, blue: CGFloat(h & 255) / 255, alpha: 1) }

let cs = CGColorSpace(name: CGColorSpace.sRGB)!
let ctx = CGContext(data: nil, width: Int(size), height: Int(size), bitsPerComponent: 8, bytesPerRow: 0, space: cs,
                    bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
let grad = CGGradient(colorsSpace: cs, colors: [rgb(0x1E88E5), rgb(0x0D3C8C)] as CFArray, locations: [0, 1])!
ctx.drawLinearGradient(grad, start: p(0, 0), end: p(108, 108), options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])

let r = 8 * k
let bubble = CGMutablePath()
bubble.move(to: p(33, 31))
bubble.addArc(tangent1End: p(83, 31), tangent2End: p(83, 71), radius: r)
bubble.addArc(tangent1End: p(83, 71), tangent2End: p(25, 71), radius: r)
bubble.addLine(to: p(48, 71)); bubble.addLine(to: p(36, 81)); bubble.addLine(to: p(36, 71))
bubble.addArc(tangent1End: p(25, 71), tangent2End: p(25, 31), radius: r)
bubble.addArc(tangent1End: p(25, 31), tangent2End: p(83, 31), radius: r)
bubble.closeSubpath()
ctx.addPath(bubble); ctx.setFillColor(rgb(0xFFFFFF)); ctx.fillPath()

ctx.setLineWidth(5 * k); ctx.setLineCap(.round)
for (y, x2, c) in [(42.0, 73.0, 0x0D3C8C), (51, 67, 0x0D3C8C), (60, 53, 0x2E9E44)] as [(Double, Double, UInt32)] {
    ctx.setStrokeColor(rgb(c)); ctx.move(to: p(35, y)); ctx.addLine(to: p(x2, y)); ctx.strokePath()
}
let rep = NSBitmapImageRep(cgImage: ctx.makeImage()!)
try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: CommandLine.arguments[1]))
