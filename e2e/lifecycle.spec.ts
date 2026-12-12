import { expect, test, type Page } from '@playwright/test'
import { open, watchErrors } from './helpers'

type Mount = 'rx' | 'renderto'
type Hold = 'sync' | '0' | '5' | '20'

async function runLab(page: Page, cycles: string, hold: Hold, mount: Mount, guard: 'unguarded' | 'guarded' = 'unguarded') {
  await page.getByTestId(`cycles-${cycles}`).click()
  await page.getByTestId(`hold-${hold}`).click()
  await page.getByTestId(`mount-${mount}`).click()
  await page.getByTestId(`guard-${guard}`).click()
  const before = await page.getByTestId('lab-report').count()
  await page.getByTestId('lab-run').click()
  await expect(page.getByTestId('lab-report')).toHaveCount(before + 1, { timeout: 120_000 })
  const attrs = await page.getByTestId('lab-report').first().evaluate((r) => ({ ...(r as HTMLElement).dataset }))
  test.info().annotations.push({ type: `${mount} ${guard} ${cycles}x hold ${hold}`, description: JSON.stringify(attrs) })
  return attrs
}

test.describe('Rx lifecycle', () => {
  let errors: string[]
  test.beforeEach(async ({ page }) => {
    errors = watchErrors(page)
    await open(page, 'lifecycle')
  })
  test.afterEach(() => expect(errors).toEqual([]))

  for (const mount of ['rx', 'renderto'] as const) {
    test(`${mount}: 2000 mount/unmount cycles leave nothing behind`, async ({ page }) => {
      const r = await runLab(page, '2000', '0', mount)
      expect(r.live).toBe('0')
      expect(r.zombies).toBe('0')
      expect(r.lateMounts).toBe('0')
      expect(r.leakFree).toBe('true')
    })

    test(`${mount}: with timers firing (hold 5 ms)`, async ({ page }) => {
      const r = await runLab(page, '100', '5', mount)
      expect(r.live).toBe('0')
      expect(r.zombies).toBe('0')
      expect(r.leakFree).toBe('true')
    })

    // Documents uni-dom 2026.12.1: onMount comes from a MutationObserver callback, so a component
    // unmounted in the same task gets onMount *after* beforeUnmount. If this starts failing because
    // lateMounts is 0, uni has changed the ordering: update docs/results.md.
    test(`${mount}: same-task unmount runs onMount late, which leaks without a guard`, async ({ page }) => {
      const r = await runLab(page, '100', 'sync', mount, 'unguarded')
      expect(r.lateMounts).toBe('100')
      expect(r.leakFree).toBe('false')
      // Subscriptions made by uni-dom itself are still released
      expect(r.zombies).toBe('0')
    })

    test(`${mount}: same-task unmount with the onMount guard is leak free`, async ({ page }) => {
      const r = await runLab(page, '100', 'sync', mount, 'guarded')
      expect(r.lateMounts).toBe('100')
      expect(r.live).toBe('0')
      expect(r.leakFree).toBe('true')
    })
  }

  test('Rx switch removes the widget node; renderTo + cancel leaves it to the caller', async ({ page }) => {
    const rx = await runLab(page, '100', '0', 'rx')
    expect(rx.nodesLeft).toBe('0')
    await expect(page.getByTestId('lab-reactive-host').getByTestId('lab-widget')).toHaveCount(0)

    const manual = await runLab(page, '100', '0', 'renderto')
    // cancel releases listeners and subscriptions but does not detach the node
    expect(manual.nodesLeft).toBe('100')
  })
})
