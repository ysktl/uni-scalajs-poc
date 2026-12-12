import { expect, test } from '@playwright/test'
import { open, watchErrors } from './helpers'

for (const slug of ['grid', 'studio', 'lifecycle', 'about']) {
  test(`${slug}: loads and survives reloads`, async ({ page }) => {
    const errors = watchErrors(page)
    await open(page, slug)
    for (let i = 0; i < 3; i++) {
      await page.reload()
      await expect(page.locator('body')).toHaveAttribute('data-app-ready', 'true')
      await expect(page.getByTestId(`nav-${slug}`)).toHaveClass(/bg-slate-900/)
    }
    expect(errors).toEqual([])
  })
}

test('Tailwind utilities and uni-ui styles are applied', async ({ page }) => {
  await open(page, 'grid')
  // `rounded px-3 py-1` from a Scala string literal: generated only if Tailwind scanned the .scala sources
  const pad = await page.getByTestId('nav-grid').evaluate((e) => getComputedStyle(e).paddingLeft)
  expect(pad).toBe('12px')
  // uni-ui's DataTable is a CSS grid, styled by uni-ui.css
  const display = await page.locator('.uni-table__header-row').evaluate((e) => getComputedStyle(e).display)
  expect(display).toBe('grid')
  // The public/ asset resolves under base './'
  const ok = await page.locator('header img').evaluate((img: HTMLImageElement) => img.complete && img.naturalWidth > 0)
  expect(ok).toBe(true)
})
