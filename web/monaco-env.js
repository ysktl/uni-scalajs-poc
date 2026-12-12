// Monaco runs its text model work in a Web Worker. Vite bundles the worker with `?worker`.
// Only the core editor worker is needed: the query language is registered from Scala and has no
// language service of its own.
import EditorWorker from 'monaco-editor/editor/editor.worker?worker'

self.MonacoEnvironment = {
  getWorker: () => new EditorWorker(),
}
