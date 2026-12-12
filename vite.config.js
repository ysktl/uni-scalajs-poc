import { defineConfig } from 'vite'
import scalaJSPlugin from '@scala-js/vite-plugin-scalajs'
import tailwindcss from '@tailwindcss/vite'

// `vite` links with fastLinkJS, `vite build` with fullLinkJS: the plugin runs
// `sbt print app/<fast|full>LinkJSOutput` at startup and maps `scalajs:` imports to that folder.
export default defineConfig({
  root: 'web',
  base: './',
  plugins: [scalaJSPlugin({ cwd: '.', projectID: 'app' }), tailwindcss()],
  build: {
    outDir: '../dist',
    emptyOutDir: true,
    chunkSizeWarningLimit: 4096,
  },
  server: { port: 5173, strictPort: true },
  preview: { port: 4173, strictPort: true },
})
