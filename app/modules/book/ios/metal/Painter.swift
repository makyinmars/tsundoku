import Metal
import simd

/// What a side of a sheet wears: a texture, where the side starts in it, and how much of the width it shows.
struct Skin { let texture: MTLTexture, start, width: Float }

/// Draws a `Picture` into textures of the format .bgra8Unorm, which is what a CAMetalLayer hands out.
final class Painter {
  private let device: MTLDevice
  private let sheet, solid, shade: MTLRenderPipelineState
  private let deep: MTLDepthStencilState?
  /// The frame with four samples a pixel, and their depths. Both stay inside the GPU, which gives away the smooth picture alone.
  private var layers: [MTLTexture] = []

  init(device: MTLDevice) throws {
    self.device = device
    let shaders = try device.makeLibrary(source: SHADERS, options: nil)
    func pipeline(_ name: String, blended: Bool = false) throws -> MTLRenderPipelineState {
      let what = MTLRenderPipelineDescriptor()
      what.vertexFunction = shaders.makeFunction(name: name + "Vertex")
      what.fragmentFunction = shaders.makeFunction(name: name + "Fragment")
      what.rasterSampleCount = SAMPLES
      what.depthAttachmentPixelFormat = .depth32Float
      what.colorAttachments[0].pixelFormat = .bgra8Unorm
      what.colorAttachments[0].isBlendingEnabled = blended
      what.colorAttachments[0].destinationRGBBlendFactor = .oneMinusSourceAlpha
      what.colorAttachments[0].destinationAlphaBlendFactor = .oneMinusSourceAlpha
      return try device.makeRenderPipelineState(descriptor: what)
    }
    sheet = try pipeline("sheet")
    solid = try pipeline("solid")
    shade = try pipeline("shadow", blended: true)
    let nearest = MTLDepthStencilDescriptor()
    nearest.depthCompareFunction = .lessEqual
    nearest.isDepthWriteEnabled = true
    deep = device.makeDepthStencilState(descriptor: nearest)
  }

  /// The size of `target` may change from one frame to the next. No picture gives a frame one can see through.
  func draw(_ picture: Picture?, into target: MTLTexture, with commands: MTLCommandBuffer, skin: (Face) -> Skin) {
    fit(target)
    guard layers.count == 2 else { return }
    let pass = MTLRenderPassDescriptor()
    pass.colorAttachments[0].texture = layers[0]
    pass.colorAttachments[0].resolveTexture = target
    pass.colorAttachments[0].loadAction = .clear
    pass.colorAttachments[0].clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: Double(picture?.dim ?? 0))
    pass.colorAttachments[0].storeAction = .multisampleResolve
    pass.depthAttachment.texture = layers[1]
    pass.depthAttachment.loadAction = .clear
    guard let encoder = commands.makeRenderCommandEncoder(descriptor: pass) else { return }
    defer { encoder.endEncoding() }
    guard let picture else { return }

    encoder.setVertexBytes([picture.camera], length: MemoryLayout<simd_float4x4>.stride, index: 0)
    drawShadow(picture, encoder)
    encoder.setDepthStencilState(deep)
    drawSlabs(picture, encoder)
    drawSheets(picture, encoder, skin)
  }

  private func fit(_ target: MTLTexture) {
    if layers.count == 2 && layers[0].width == target.width && layers[0].height == target.height { return }
    layers = [MTLPixelFormat.bgra8Unorm, .depth32Float].compactMap { format in
      let what = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: format, width: target.width, height: target.height, mipmapped: false)
      what.textureType = .type2DMultisample
      what.sampleCount = SAMPLES
      what.usage = .renderTarget
      #if targetEnvironment(simulator)
        what.storageMode = .private
      #else
        what.storageMode = .memoryless
      #endif
      return device.makeTexture(descriptor: what)
    }
  }

  private func drawShadow(_ picture: Picture, _ encoder: MTLRenderCommandEncoder) {
    let s = picture.shadow
    if s.strength <= 0 { return }
    let box: [SIMD4<Float>] = [[s.left, s.right, -s.half - s.drop, s.half - s.drop], [s.blur, s.strength, 0, 0]]
    encoder.setRenderPipelineState(shade)
    encoder.setVertexBytes(box, length: 32, index: 1)
    encoder.setFragmentBytes(box, length: 32, index: 1)
    encoder.drawPrimitives(type: .triangleStrip, vertexStart: 0, vertexCount: 4)
  }

  private func drawSlabs(_ picture: Picture, _ encoder: MTLRenderCommandEncoder) {
    encoder.setRenderPipelineState(solid)
    for slab in picture.slabs {
      let corners = sides(slab)
      encoder.setVertexBytes(corners, length: 16 * corners.count, index: 1)
      encoder.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: corners.count)
    }
  }

  /// The bottom, top and free edge of a slab, and the hinge and flat faces of a board. Each corner is a place and its light.
  private func sides(_ slab: Slab) -> [SIMD4<Float>] {
    let dx = -cos(slab.angle), dz = sin(slab.angle), h = slab.tall / 2
    var corners: [SIMD4<Float>] = []
    func quad(_ light: Float, _ a: SIMD3<Float>, _ b: SIMD3<Float>, _ c: SIMD3<Float>, _ d: SIMD3<Float>) {
      for p in [a, b, c, a, c, d] { corners.append([slab.x + dx * p.x + dz * p.z, p.y, slab.z + dz * p.x - dx * p.z, light]) }
    }
    let base: Float = slab.paper ? 0.9 : 0.07, r = slab.reach, lo = slab.from, hi = slab.to
    quad(base * 0.86, [0, -h, lo], [r, -h, lo], [r, -h, hi], [0, -h, hi])
    quad(base * 0.7, [0, h, lo], [r, h, lo], [r, h, hi], [0, h, hi])
    quad(base * 0.94, [r, -h, lo], [r, h, lo], [r, h, hi], [r, -h, hi])
    if !slab.paper {
      quad(base * 0.94, [0, -h, lo], [0, h, lo], [0, h, hi], [0, -h, hi])
      quad(base, [0, -h, lo], [r, -h, lo], [r, h, lo], [0, h, lo])
      quad(base, [0, -h, hi], [r, -h, hi], [r, h, hi], [0, h, hi])
    }
    return corners
  }

  private func drawSheets(_ picture: Picture, _ encoder: MTLRenderCommandEncoder, _ skin: (Face) -> Skin) {
    let mirrored = picture.camera[0][0] < 0  // the camera swaps left and right for a book that reads from left to right
    encoder.setRenderPipelineState(sheet)
    encoder.setFrontFacing(.counterClockwise)
    for (i, s) in picture.sheets.enumerated() {
      /// The next sheet on this side is `beside`. The side itself loses the share `dark` of its light standing upright, and `across` is the page
      /// it faces. The upper side faces the reader while the sheet lies on the left, with its spine at the right of the picture.
      func side(_ face: Face, lower: Bool, beside: SIMD3<Float>, dark: Float, across: Float) {
        let wear = skin(face), spine: Float = lower == mirrored ? 1 : 0
        let side = Side(
          pose: s.pose, beside: beside, lie: s.lie, ends: [wear.start + wear.width * spine, wear.start + wear.width * (1 - spine)], dark: [dark, across],
          fold: s.page ? 1 : 0, shade: picture.shade)
        encoder.setVertexBytes([side], length: MemoryLayout<Side>.stride, index: 1)
        encoder.setFragmentTexture(wear.texture, index: 0)
        encoder.setCullMode(lower == mirrored ? .back : .front)
        // Where two sheets touch, a few steps of depth say which one lies on top: on the left the later one, on the right the earlier one.
        encoder.setDepthBias(Float(lower ? i : -i) * STEPS, slopeScale: 0, clamp: 0)
        encoder.drawPrimitives(type: .triangleStrip, vertexStart: 0, vertexCount: 4, instanceCount: (POINTS - 1) * ROWS)
      }
      // Each side is shaded by the sheet beside it. The outside of the cover has none, and keeps its light.
      if let upper = s.upper {
        side(upper, lower: false, beside: s.page ? picture.sheets[i + 1].pose : s.pose, dark: s.page ? FRONT : 0, across: s.page ? .pi : 0)
      }
      if let lower = s.lower { side(lower, lower: true, beside: picture.sheets[i - 1].pose, dark: s.page ? BACK : INSIDE, across: 0) }
    }
  }
}

/// It lies in memory as its twin in the shaders does.
private struct Side { let pose, beside: SIMD3<Float>, lie: SIMD4<Float>, ends, dark: SIMD2<Float>, fold, shade: Float }

private let SAMPLES = 4

/// Points from the spine to the free edge, and rows from the top of a page to the bottom: a leaf pulled at a corner is slanted.
private let POINTS = 33
private let ROWS = 8

/// The share of its light that a side loses standing upright, as measured in the reference video.
private let FRONT: Float = 0.39
private let BACK: Float = 0.32
private let INSIDE: Float = 0.16

/// Steps of the depth buffer between two touching sheets. Rounding is off by up to three, and the thinnest gap in a book has hundreds.
private let STEPS: Float = 8

private let SHADERS = """
#include <metal_stdlib>
using namespace metal;

// The camera's depths go from -1 to 1. Metal's begin at 0.
static float4 seen(constant float4x4 &camera, float3 at) {
  float4 spot = camera * float4(at, 1);
  spot.z = (spot.z + spot.w) / 2;
  return spot;
}

struct Side { float3 pose, beside; float4 lie; float2 ends, dark; float fold, shade; };
struct Paper { float4 at [[position]]; float2 spot; float light, along; float fold [[flat]]; };

// The straight line from the spine to a point of a sheet: its angle and its length.
static float2 line(float3 sheet, float row, float s) {
  float turn = (sheet.x - mix(sheet.y, sheet.z, row)) * s * 0.5;
  return float2(sheet.x - turn, s * (abs(turn) < 0.01 ? 1 - turn * turn / 6 : sin(turn) / turn));
}

// The share of the sky that a sheet reaching to one point hides from another.
static float hidden(float2 to, float2 from) {
  float gap = abs(to.x - from.x);
  float2 way = float2(to.y * cos(gap) - from.y, to.y * sin(gap));
  return 0.5 + 0.5 * way.x / max(length(way), 0.0001);
}

// The curve is that of point() in Leaf.swift, for every row between the two corners of the free edge.
vertex Paper sheetVertex(uint corner [[vertex_id]], uint square [[instance_id]], constant float4x4 &camera [[buffer(0)]], constant Side &side [[buffer(1)]]) {
  float along = float(square % \(POINTS - 1) + (corner & 1)) / \(POINTS - 1), row = float(square / \(POINTS - 1) + (corner >> 1)) / \(ROWS);
  float2 here = line(side.pose, row, along);
  float r = side.lie.x * here.y;
  float upright = sin(mix(side.pose.x, mix(side.pose.y, side.pose.z, row), along));
  // The page across hides a part too, but that is in the measured loss already.
  float more = side.dark.x > 0 ? max(0.0, hidden(line(side.beside, row, 1), here) - hidden(float2(side.dark.y, 1), here)) : 0;
  Paper out;
  out.at = seen(camera, float3(side.lie.y - r * cos(here.x), mix(side.lie.w, -side.lie.w, row), side.lie.z + r * sin(here.x)));
  out.spot = float2(mix(side.ends.x, side.ends.y, along), row);
  out.light = mix(1.0, (1 - side.dark.x * upright) * (1 - 0.15 * more), side.shade);
  out.along = along;
  out.fold = side.fold;
  return out;
}

// The fold darkens a page towards the spine, as measured in the reference video. The noise is too weak to see and breaks up bands.
fragment float4 sheetFragment(Paper in [[stage_in]], texture2d<float> picture [[texture(0)]]) {
  constexpr sampler smooth(filter::linear, mip_filter::linear, max_anisotropy(4));
  float shade = in.light * (1 - in.fold * (0.28 * exp(-in.along * 28.6) + 0.4 * exp(-in.along * 500)));
  float noise = fract(52.9829189 * fract(dot(in.at.xy, float2(0.06711056, 0.00583715)))) - 0.5;
  return float4(picture.sample(smooth, in.spot).rgb * shade + (shade < 0.999 ? noise / 255 : 0), 1);
}

struct Tone { float4 at [[position]]; float light; };

vertex Tone solidVertex(uint id [[vertex_id]], constant float4x4 &camera [[buffer(0)]], constant float4 *corners [[buffer(1)]]) {
  return { seen(camera, corners[id].xyz), corners[id].w };
}

fragment float4 solidFragment(Tone in [[stage_in]]) { return float4(float3(in.light), 1); }

struct Shadow { float4 box; float2 soft; };
struct Ground { float4 at [[position]]; float2 spot; };

vertex Ground shadowVertex(uint id [[vertex_id]], constant float4x4 &camera [[buffer(0)]], constant Shadow &shadow [[buffer(1)]]) {
  float2 at = float2(id >> 1, id & 1);
  float wide = shadow.soft.x * 3;
  float2 spot = float2(mix(shadow.box.x - wide, shadow.box.y + wide, at.x), mix(shadow.box.z - wide, shadow.box.w + wide, at.y));
  return { seen(camera, float3(spot, 0)), spot };
}

static float4 bell(float4 x) {
  float4 s = sign(x), a = abs(x);
  x = 1 + (0.278393 + (0.230389 + 0.078108 * (a * a)) * a) * a;
  x *= x;
  return s - s / (x * x);
}

// A box blurred by a bell curve, in closed form.
fragment float4 shadowFragment(Ground in [[stage_in]], constant Shadow &shadow [[buffer(1)]]) {
  float4 far = float4(in.spot.x - shadow.box.xy, in.spot.y - shadow.box.zw) / (shadow.soft.x * 1.41421356);
  float4 b = 0.5 + 0.5 * bell(far);
  return float4(0, 0, 0, shadow.soft.y * (b.x - b.y) * (b.z - b.w));
}
"""
