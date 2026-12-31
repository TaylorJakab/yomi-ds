// On-device Japanese -> English translation (Mozilla model, Bergamot engine).
var Module = {};
let ready, service, model;
const MAP = {
  int8_prepare_a: 'int8PrepareAFallback', int8_prepare_b: 'int8PrepareBFallback',
  int8_prepare_b_from_transposed: 'int8PrepareBFromTransposedFallback',
  int8_prepare_b_from_quantized_transposed: 'int8PrepareBFromQuantizedTransposedFallback',
  int8_prepare_bias: 'int8PrepareBiasFallback',
  int8_multiply_and_add_bias: 'int8MultiplyAndAddBiasFallback',
  int8_select_columns_of_b: 'int8SelectColumnsOfBFallback'
};
function mem(buf, align) {
  const m = new Module.AlignedMemory(buf.byteLength, align);
  m.getByteArrayView().set(new Int8Array(buf));
  return m;
}
function load(d) {
  return new Promise((ok, bad) => {
    Module.instantiateWasm = (info, accept) => {
      const gemm = Object.fromEntries(Object.entries(MAP).map(([k, v]) => [k, (...a) => Module.asm[v](...a)]));
      WebAssembly.instantiate(d.wasm, { ...info, wasm_gemm: gemm }).then(r => accept(r.instance)).catch(bad);
      return {};
    };
    Module.print = Module.printErr = () => {};
    Module.onAbort = e => bad(new Error('abort ' + e));
    Module.onRuntimeInitialized = () => {
      try {
        service = new Module.BlockingService({ cacheSize: 0 });
        const vocabs = new Module.AlignedMemoryList();
        vocabs.push_back(mem(d.vocab, 64));
        const cfg = ['beam-size: 1', 'normalize: 1.0', 'word-penalty: 0', 'cpu-threads: 0',
          'gemm-precision: int8shiftAlphaAll', 'skip-cost: true', 'alignment: soft', 'quiet: true',
          'quiet-translation: true', 'max-length-break: 128', 'mini-batch-words: 256',
          'workspace: 16', 'max-length-factor: 2.0', ''].join('\n');
        model = new Module.TranslationModel(cfg, mem(d.model, 256), mem(d.lex, 64), vocabs, null);
        d.model = d.lex = d.vocab = d.wasm = d.glue = null;
        ok();
      } catch (e) { bad(e); }
    };
    self.Module = Module;
    (0, eval)(d.glue);
  });
}
function translate(texts) {
  const input = new Module.VectorString(), opts = new Module.VectorResponseOptions();
  texts.forEach(t => { input.push_back(t); opts.push_back({ qualityScores: false, alignment: false, html: false }); });
  const res = service.translate(model, input, opts);
  const out = texts.map((_, i) => res.get(i).getTranslatedText());
  input.delete(); opts.delete(); res.delete();
  return out;
}
onmessage = async e => {
  const d = e.data;
  try {
    if (d.type === 'load') { ready = load(d); await ready; postMessage({ type: 'ready' }); }
    else { await ready; postMessage({ id: d.id, out: translate(d.texts) }); }
  } catch (err) { postMessage({ id: d.id, type: 'error', error: String(err && err.message || err) }); }
};
