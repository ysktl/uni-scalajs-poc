import { expect, test, type Page } from '@playwright/test'
import { writeFileSync } from 'node:fs'
import { metric, metricCount, open } from './helpers'

// Opt-in (PERF=1 npm run e2e -- perf): numbers for docs/results.md, not pass/fail gates.
test.skip(process.env.PERF !== '1', 'set PERF=1 to collect performance numbers')
test.setTimeout(1_200_000)
// Exact heap numbers: without the flag Chromium quantizes performance.memory; gc() before reading
test.use({ launchOptions: { args: ['--enable-precise-memory-info', '--js-flags=--expose-gc'] } })

const modesFor = (size: number) =>
  size <= 50_000 ? (['Virtual', 'Plain', 'PlainRowRx'] as const) : (['Virtual', 'Plain'] as const)

type Row = Record<string, string | number>

async function scrollJank(page: Page, selector: string) {
  return page.evaluate(async (sel) => {
    const el = document.querySelector(sel) as HTMLElement
    const deltas: number[] = []
    let last = performance.now()
    for (let i = 0; i < 120; i++) {
      el.scrollTop += 400
      await new Promise((r) => requestAnimationFrame(() => r(null)))
      const now = performance.now()
      deltas.push(now - last)
      last = now
    }
    deltas.sort((a, b) => a - b)
    return {
      p50: deltas[Math.floor(deltas.length * 0.5)],
      p95: deltas[Math.floor(deltas.length * 0.95)],
      max: deltas[deltas.length - 1],
      over50ms: deltas.filter((d) => d > 50).length,
    }
  }, selector)
}

async function op(page: Page, label: string, action: () => Promise<void>) {
  const n = await metricCount(page)
  await action()
  await page.waitForFunction((n) => (window as any).__pocMetrics.length > n, n, { timeout: 300_000 })
  return metric(page, label)
}

test('collect DataGrid numbers', async ({ page, browserName }) => {
  const rows: Row[] = []
  await open(page, 'grid')
  for (const size of [10_000, 50_000, 100_000]) {
    for (const mode of modesFor(size)) {
      await page.getByTestId(`mode-${mode.toLowerCase()}`).click()
      await page.waitForTimeout(200)
      const gen = await op(page, `generate ${size} rows [${mode}]`, () => page.getByTestId(`size-${size}`).click())
      const r: Row = { browser: browserName, size, mode, generateFrameMs: +gen.frameMs.toFixed(1) }
      r.domNodes = await page.evaluate(() => document.querySelectorAll('*').length)
      r.heapMb = await page.evaluate(() => {
        ;(window as any).gc?.()
        return +(((performance as any).memory?.usedJSHeapSize ?? 0) / 1048576).toFixed(1)
      })

      const search = page.getByTestId('search')
      r.searchMs = +(await op(page, `search [${mode}]`, () => search.fill('Kyoto'))).frameMs.toFixed(1)
      r.clearSearchMs = +(await op(page, `search [${mode}]`, () => search.fill(''))).frameMs.toFixed(1)

      const sort = await op(page, `sort salary ↓ [${mode}]`, () => page.getByTestId('sort-salary-descending').click())
      r.sortMs = +sort.frameMs.toFixed(1)
      r.sortDomAdded = sort.domAdded
      await op(page, `unsort [${mode}]`, () => page.getByRole('button', { name: 'Unsort' }).click())

      const u1 = await op(page, `update 1 row [${mode}]`, () => page.getByTestId('update-1').click())
      r.update1Ms = +u1.frameMs.toFixed(1)
      r.update1Dom = `+${u1.domAdded}/-${u1.domRemoved}/attr ${u1.domAttributes}`
      const u100 = await op(page, `update 100 rows [${mode}]`, () => page.getByTestId('update-100').click())
      r.update100Ms = +u100.frameMs.toFixed(1)
      r.update100Dom = `+${u100.domAdded}/-${u100.domRemoved}/attr ${u100.domAttributes}`

      const sel = mode === 'Virtual' ? '[data-testid=virtual-table]' : '[data-testid=plain-table]'
      if (mode !== 'Virtual') {
        const s1 = await op(page, `select row [${mode}]`, () => page.locator(`${sel} tbody tr`).nth(3).click())
        r.selectRowMs = +s1.frameMs.toFixed(1)
        r.selectRowDom = `+${s1.domAdded}/-${s1.domRemoved}/attr ${s1.domAttributes}`
        await op(page, `clear selection [${mode}]`, () => page.getByRole('button', { name: 'Clear selection' }).click())
      }
      const j = await scrollJank(page, sel)
      r.scrollP95Ms = +j.p95.toFixed(1)
      r.scrollMaxMs = +j.max.toFixed(1)
      r.scrollFramesOver50ms = j.over50ms
      r.longTasks = await page.evaluate(() => (window as any).__pocLongTasks.length)
      rows.push(r)
      console.log(JSON.stringify(r))
    }
  }
  
  writeFileSync(`docs/perf-${browserName}.json`, JSON.stringify(rows, null, 2))
  expect(rows.length).toBe(8)
})
