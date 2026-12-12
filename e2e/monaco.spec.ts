import { expect, test, type Page } from '@playwright/test'
import { open, watchErrors } from './helpers'

const editorText = (page: Page) =>
  page.getByTestId('monaco-host').locator('.view-lines').innerText().then((t) => t.replace(/ /g, ' '))

// Monaco picks its primary modifier from the user agent, not the OS. Playwright's WebKit reports a
// Mac UA even on Linux, where `ControlOrMeta` would send Control.
const selectAll = async (page: Page) =>
  page.keyboard.press((await page.evaluate(() => navigator.userAgent.includes('Macintosh'))) ? 'Meta+A' : 'Control+A')

test.describe('Monaco', () => {
  let errors: string[]
  test.beforeEach(async ({ page }) => {
    errors = watchErrors(page)
    await open(page, 'studio')
    await expect(page.getByTestId('monaco-host').locator('.monaco-editor')).toBeVisible()
  })
  test.afterEach(() => expect(errors).toEqual([]))

  test('Scala sets the initial text', async ({ page }) => {
    await expect.poll(() => editorText(page)).toContain('dept == Engineering')
    await expect(page.getByTestId('studio-ok')).toContainText('644 matching rows')
  })

  test('typing reaches the Scala RxVar, and type errors become markers', async ({ page }) => {
    await page.getByTestId('monaco-host').locator('.view-lines').click()
    await selectAll(page)
    await page.keyboard.type('age > Engineering')
    await expect(page.getByTestId('scala-text')).toHaveText('age > Engineering')
    await expect(page.getByTestId('studio-errors')).toContainText("expected Int, but 'Engineering' is a Dept")
    await expect(page.getByTestId('monaco-host').locator('.squiggly-error')).toHaveCount(1)
  })

  test('Scala → editor: examples replace the text', async ({ page }) => {
    await page.getByTestId('example-2').click()
    await expect.poll(() => editorText(page)).toContain('level >= Staff && !active')
    await expect(page.getByTestId('scala-text')).toHaveText('level >= Staff && !active')
  })

  test('remounting 20 times leaves exactly one editor and one model', async ({ page }) => {
    for (let i = 0; i < 20; i++) await page.getByTestId('toggle-editor').click()
    await expect(page.getByTestId('monaco-registry')).toHaveText('editors=1 models=1 mounted=1')
    await page.getByTestId('toggle-editor').click()
    await expect(page.getByTestId('monaco-registry')).toHaveText('editors=0 models=0 mounted=0')
  })

  test('leaving the page and coming back: the old editor was disposed', async ({ page }) => {
    for (let i = 0; i < 5; i++) {
      await page.getByTestId('nav-grid').click()
      await expect(page.getByTestId('grid-status')).toBeVisible()
      await page.getByTestId('nav-studio').click()
    }
    // A leaked editor from an earlier visit would make this editors=2..6
    await expect(page.getByTestId('monaco-registry')).toHaveText('editors=1 models=1 mounted=1')
  })

  test('apply to grid', async ({ page }) => {
    await page.getByTestId('apply-to-grid').click()
    await expect(page.getByTestId('grid-status')).toContainText('644 visible')
  })
})
