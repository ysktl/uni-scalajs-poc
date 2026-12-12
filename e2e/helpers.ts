import { expect, type Page } from '@playwright/test'

export type Metric = {
  label: string
  syncMs: number
  frameMs: number
  domAdded: number
  domRemoved: number
  domAttributes: number
  domText: number
  longTasks: number
}

/** Fails the test on any uncaught page error. */
export function watchErrors(page: Page): string[] {
  const errors: string[] = []
  page.on('pageerror', (e) => errors.push(e.message))
  return errors
}

export async function open(page: Page, slug: string) {
  await page.goto(`/#/${slug}`)
  await expect(page.locator('body')).toHaveAttribute('data-app-ready', 'true')
}

/** Waits for the metric with this label (recorded a frame after the operation) and returns it. */
export async function metric(page: Page, label: string): Promise<Metric> {
  const handle = await page.waitForFunction(
    (l) => (window as any).__pocMetrics?.findLast((m: Metric) => m.label === l),
    label,
  )
  return (await handle.jsonValue()) as Metric
}

export async function metricCount(page: Page): Promise<number> {
  return page.evaluate(() => (window as any).__pocMetrics?.length ?? 0)
}

/** "1,234 visible / 10,000 rows · 0 selected" -> 1234 */
export async function visibleCount(page: Page): Promise<number> {
  const text = (await page.getByTestId('grid-status').textContent()) ?? ''
  return Number(text.split(' visible')[0].replaceAll(',', ''))
}
