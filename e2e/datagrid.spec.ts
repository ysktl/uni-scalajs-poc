import { expect, test } from '@playwright/test'
import { metric, open, visibleCount, watchErrors } from './helpers'

test.describe('DataGrid', () => {
  let errors: string[]
  test.beforeEach(async ({ page }) => {
    errors = watchErrors(page)
    await open(page, 'grid')
  })
  test.afterEach(() => expect(errors).toEqual([]))

  test('10k rows, but the virtual table renders only the rows in view', async ({ page }) => {
    await expect(page.getByTestId('grid-status')).toContainText('10,000 visible / 10,000 rows')
    const rendered = await page.getByTestId('virtual-table').locator('.uni-list__row').count()
    expect(rendered).toBeGreaterThan(5)
    expect(rendered).toBeLessThan(100)
    const initial = await metric(page, 'initial render')
    test.info().annotations.push({ type: 'initial render ms', description: initial.frameMs.toFixed(1) })
  })

  test('quick search filters by name or city', async ({ page }) => {
    await page.getByTestId('search').fill('Kyoto')
    await expect.poll(() => visibleCount(page)).toBeLessThan(10_000)
    const n = await visibleCount(page)
    expect(n).toBeGreaterThan(500)
    await page.getByTestId('search').fill('')
    await expect.poll(() => visibleCount(page)).toBe(10_000)
  })

  test('typed query filters; type errors are shown with their span', async ({ page }) => {
    const q = page.getByTestId('query')
    await q.fill('dept == Engineering && salary >= 120000')
    await q.press('Enter')
    await expect.poll(() => visibleCount(page)).toBe(644)

    await q.fill('salary > Engineering')
    await q.press('Enter')
    await expect(page.getByTestId('query-errors')).toContainText("expected Money, but 'Engineering' is a Dept")
  })

  test('sort by salary, descending', async ({ page }) => {
    await page.getByTestId('sort-salary-descending').click()
    await metric(page, 'sort salary ↓ [Virtual]')
    const salaries = await page
      .getByTestId('virtual-table')
      .locator('.uni-list__row')
      .evaluateAll((rows) => rows.slice(0, 5).map((r) => Number(r.children[5].textContent!.replace(/[$,]/g, ''))))
    expect(salaries).toEqual([...salaries].sort((a, b) => b - a))
  })

  test('updating one row re-renders one row (virtual)', async ({ page }) => {
    await page.getByTestId('update-1').click()
    const m = await metric(page, 'update 1 row [Virtual]')
    // At most the changed row (if in view) is replaced: a row is ~20 nodes
    expect(m.domAdded).toBeLessThanOrEqual(30)
  })

  test('plain table: all rows in the DOM; one-row update stays local', async ({ page }) => {
    await page.getByTestId('mode-plain').click()
    const sw = await metric(page, 'switch to Plain')
    test.info().annotations.push({ type: 'plain render 10k ms', description: sw.frameMs.toFixed(1) })
    await expect(page.getByTestId('plain-table').locator('tbody tr')).toHaveCount(10_000)

    await page.getByTestId('update-1').click()
    const m = await metric(page, 'update 1 row [Plain]')
    expect(m.domAdded).toBeLessThanOrEqual(30)
    expect(m.domRemoved).toBeLessThanOrEqual(30)

    await page.getByTestId('plain-table').locator('tbody tr').first().click()
    await expect(page.getByTestId('grid-status')).toContainText('1 selected')
  })

  test('raise selected: a typed bulk update', async ({ page }) => {
    await page.getByTestId('mode-plain').click()
    const first = page.getByTestId('plain-table').locator('tbody tr').first()
    const before = Number((await first.locator('td').nth(5).textContent())!.replace(/[$,]/g, ''))
    await first.click()
    await page.getByTestId('raise-selected').click()
    await expect
      .poll(async () => Number((await first.locator('td').nth(5).textContent())!.replace(/[$,]/g, '')))
      .toBeCloseTo(before * 1.05, 1)
  })
})
