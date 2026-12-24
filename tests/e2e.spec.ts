import { expect, test } from '@playwright/test'

test('owner setup through persisted board lifecycle and logout', async ({ page }, info) => {
  const username = process.env.KANBAN_TEST_OWNER_USERNAME
  const password = process.env.KANBAN_TEST_OWNER_PASSWORD
  if (!username || !password) throw new Error('Disposable browser owner credentials are required')

  await page.goto('/')
  await expect(page.locator('html')).toHaveAttribute('lang', 'en')
  await expect(page.locator('body')).not.toContainText(/\p{Script=Han}/u)
  await page.getByRole('button', { name: 'First-time setup' }).click()
  await page.getByLabel('Username').fill(username)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Create owner' }).click()
  await expect(page.getByText('Owner created. Log in to continue.')).toBeVisible()
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Log in', exact: true }).last().click()
  await expect(page.getByRole('heading', { name: 'Projects' })).toBeVisible()

  await page.getByPlaceholder('New project name').fill('Browser project')
  await page.getByRole('button', { name: 'Create project' }).click()
  await expect(page.getByRole('heading', { name: 'Browser project' })).toBeVisible()
  const todo = page.getByRole('region', { name: 'To Do list' })
  const done = page.getByRole('region', { name: 'Done list' })
  await expect(todo).toBeVisible()
  await expect(page.getByRole('region', { name: 'In Progress list' })).toBeVisible()
  await expect(done).toBeVisible()

  await page.getByPlaceholder('New list name').fill('Review')
  await page.getByRole('button', { name: 'Add list' }).click()
  await expect(page.getByRole('region', { name: 'Review list' })).toBeVisible()
  await todo.getByRole('button', { name: 'New card' }).click()
  await todo.getByPlaceholder('Card title').fill('First card')
  await todo.getByPlaceholder('Description (optional)').fill('A detail')
  await todo.getByRole('button', { name: 'Add card' }).click()
  await expect(todo.getByText('First card', { exact: true })).toBeVisible()
  await todo.getByRole('button', { name: 'New card' }).click()
  await todo.getByPlaceholder('Card title').fill('Second card')
  // Commit at the server, then drop the response before the client sees it.
  await page.route(
    '**/api/lists/*/cards',
    async (route) => {
      const response = await route.fetch()
      expect(response.status()).toBe(201)
      await route.abort('connectionreset')
    },
    { times: 1 },
  )
  await todo.getByRole('button', { name: 'Add card' }).click()
  await expect(page.getByRole('alert')).toContainText('Could not confirm')
  await expect(todo.getByRole('button', { name: 'Add card' })).toBeDisabled()
  await page.getByRole('button', { name: 'Refresh' }).click()
  await expect(todo.getByText('Second card', { exact: true })).toHaveCount(1)
  await todo.getByRole('button', { name: 'Cancel' }).click()
  await done.getByRole('button', { name: 'Settings for Done' }).click()
  await done.getByText('WIP limit').click()
  await done.getByLabel('Max cards').fill('1')
  await done.getByRole('button', { name: 'Apply' }).click()
  await expect(done.getByRole('progressbar')).toHaveAttribute('max', '1')
  await done.getByRole('button', { name: 'Settings for Done' }).click()
  await todo.getByRole('button', { name: 'Actions for First card' }).click()
  await todo.getByRole('button', { name: 'Move First card down' }).click()
  await expect(todo.locator('.card-tile').first()).toContainText('Second card')
  await todo.getByLabel('Destination for First card').selectOption({ label: 'Done' })
  await todo.getByRole('button', { name: 'Move First card to selected list' }).click()
  await expect(done.getByText('First card', { exact: true })).toBeVisible()
  await expect(page.locator('body')).not.toContainText(/\p{Script=Han}/u)
  await expect(done.getByText(/At capacity/)).toBeVisible()
  await expect(done.getByRole('button', { name: 'New card' })).toHaveCount(0)
  await page.getByLabel('Filter cards').fill('detail')
  await expect(todo.getByText('Second card')).toHaveCount(0)
  await expect(done.getByText('First card')).toBeVisible()
  await page.getByLabel('Filter cards').clear()
  await page.screenshot({ path: info.outputPath('board.png') })
  await page.setViewportSize({ width: 390, height: 844 })
  await expect
    .poll(() => page.evaluate(() => document.documentElement.scrollWidth))
    .toBeLessThanOrEqual(390)
  await expect(page.getByRole('region', { name: 'Done list' })).toBeVisible()
  await page.screenshot({ path: info.outputPath('board-mobile.png'), fullPage: true })
  await page.setViewportSize({ width: 1440, height: 900 })

  await page.reload()
  await expect(page.getByRole('heading', { name: 'Projects' })).toBeVisible()
  await page.getByRole('button', { name: 'Browser project' }).click()
  await expect(
    page.getByRole('region', { name: 'Done list' }).getByText('First card', { exact: true }),
  ).toBeVisible()
  await expect(page.getByRole('region', { name: 'Review list' })).toBeVisible()

  await expect(done.getByText(/At capacity/)).toBeVisible()
  await done.getByRole('button', { name: 'Actions for First card' }).click()
  page.once('dialog', (dialog) => void dialog.accept())
  await done.getByRole('button', { name: 'Delete card' }).click()
  await expect(
    page.getByRole('region', { name: 'Done list' }).getByText('First card', { exact: true }),
  ).toHaveCount(0)
  page.once('dialog', (dialog) => void dialog.accept())
  await page.getByRole('button', { name: 'Settings for Review' }).click()
  await page
    .getByRole('region', { name: 'Review list' })
    .getByRole('button', { name: 'Delete list' })
    .click()
  await expect(page.getByRole('region', { name: 'Review list' })).toHaveCount(0)
  await page.getByRole('button', { name: 'Go to projects' }).click()
  page.once('dialog', (dialog) => void dialog.accept())
  await page.getByRole('button', { name: 'Delete', exact: true }).click()
  await expect(page.getByText(/No projects yet/)).toBeVisible()
  await page.getByRole('button', { name: 'Log out' }).click()
  await expect(page.getByRole('button', { name: 'First-time setup' })).toBeVisible()
})
