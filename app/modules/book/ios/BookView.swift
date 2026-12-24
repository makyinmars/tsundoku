import ExpoModulesCore
import Metal
import QuartzCore

// PROTOTYPE: one triangle over the shelf while a book is open.
final class BookView: ExpoView, CAMetalDisplayLinkDelegate {
  let onMessage = EventDispatcher()
  private var book: String?
  private let metal = CAMetalLayer()
  private let device = MTLCreateSystemDefaultDevice()!
  private lazy var queue = device.makeCommandQueue()!
  private lazy var pipeline: MTLRenderPipelineState = {
    let text = """
    #include <metal_stdlib>
    using namespace metal;
    struct Out { float4 at [[position]]; float2 tint; };
    vertex Out corner(uint i [[vertex_id]], constant float &turn [[buffer(0)]]) {
      float a = turn + float(i) * 2.0944;
      return { float4(cos(a) * 0.6, sin(a) * 0.8, 0, 1), float2(i & 1, i >> 1) };
    }
    fragment float4 colour(Out in [[stage_in]]) { return float4(in.tint, 0.6, 1); }
    """
    let library = try! device.makeLibrary(source: text, options: nil)
    let what = MTLRenderPipelineDescriptor()
    what.vertexFunction = library.makeFunction(name: "corner")
    what.fragmentFunction = library.makeFunction(name: "colour")
    what.colorAttachments[0].pixelFormat = .bgra8Unorm
    return try! device.makeRenderPipelineState(descriptor: what)
  }()
  private var link: CAMetalDisplayLink?
  private var frames = 0

  required init(appContext: AppContext? = nil) {
    super.init(appContext: appContext)
    backgroundColor = .clear
    metal.device = device
    metal.pixelFormat = .bgra8Unorm
    metal.isOpaque = false
    layer.addSublayer(metal)
  }

  func show(_ value: [String: Any]) {
    book = value["book"] as? String
    NSLog("tsundoku: value \(value)")
    link?.isPaused = false
    if let book { onMessage(["data": #"{"At":{"book":"\#(book)","page":7}}"#]) }
  }

  override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? { book == nil ? nil : self }

  override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
    guard let book else { return }
    onMessage(["data": #"{"Middle":{"book":"\#(book)"}}"#])
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    metal.frame = bounds
    metal.contentsScale = window?.screen.nativeScale ?? 2
    metal.drawableSize = CGSize(width: bounds.width * metal.contentsScale, height: bounds.height * metal.contentsScale)
  }

  override func didMoveToWindow() {
    super.didMoveToWindow()
    link?.invalidate()
    link = nil
    guard window != nil else { return }
    link = CAMetalDisplayLink(metalLayer: metal)
    link!.delegate = self
    link!.preferredFrameLatency = 1
    link!.add(to: .main, forMode: .common)
  }

  func metalDisplayLink(_ link: CAMetalDisplayLink, needsUpdate update: CAMetalDisplayLink.Update) {
    let pass = MTLRenderPassDescriptor()
    pass.colorAttachments[0].texture = update.drawable.texture
    pass.colorAttachments[0].loadAction = .clear
    pass.colorAttachments[0].clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 0)
    pass.colorAttachments[0].storeAction = .store
    let commands = queue.makeCommandBuffer()!
    let encoder = commands.makeRenderCommandEncoder(descriptor: pass)!
    if book != nil {
      var turn = Float(frames) / 60
      encoder.setRenderPipelineState(pipeline)
      encoder.setVertexBytes(&turn, length: 4, index: 0)
      encoder.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
    }
    encoder.endEncoding()
    commands.present(update.drawable)
    commands.commit()
    frames += 1
    if book == nil { link.isPaused = true }
  }
}
