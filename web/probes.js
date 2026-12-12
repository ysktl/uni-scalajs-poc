// Measurement hooks, installed before the Scala.js module runs (imported first by main.js).
// Scala reads them through poc.app.Browser.

// Count listeners on window and document: add - remove, ignoring duplicate adds and unknown removes,
// like the browser does.
window.__pocListeners = 0
// Live listeners by "target:type", for diagnosing a count that moves
window.__pocListenerTypes = {}
for (const target of [window, document]) {
  const registered = new Map() // listener -> Set of "type|capture"
  const key = (type, opts) => `${type}|${typeof opts === 'boolean' ? opts : !!opts?.capture}`
  const add = target.addEventListener
  const remove = target.removeEventListener
  target.addEventListener = function (type, fn, opts) {
    if (fn) {
      const keys = registered.get(fn) ?? new Set()
      if (!keys.has(key(type, opts))) {
        keys.add(key(type, opts))
        registered.set(fn, keys)
        window.__pocListeners++
        const t = `${target === window ? 'window' : 'document'}:${type}`
        window.__pocListenerTypes[t] = (window.__pocListenerTypes[t] ?? 0) + 1
      }
    }
    return add.call(this, type, fn, opts)
  }
  target.removeEventListener = function (type, fn, opts) {
    const keys = fn && registered.get(fn)
    if (keys?.delete(key(type, opts))) {
      window.__pocListeners--
      window.__pocListenerTypes[`${target === window ? 'window' : 'document'}:${type}`]--
    }
    return remove.call(this, type, fn, opts)
  }
}

// Long tasks (Chromium): durations in ms
window.__pocLongTasks = []
if (PerformanceObserver.supportedEntryTypes?.includes('longtask')) {
  new PerformanceObserver((list) => {
    for (const e of list.getEntries()) window.__pocLongTasks.push(e.duration)
  }).observe({ type: 'longtask', buffered: true })
}
