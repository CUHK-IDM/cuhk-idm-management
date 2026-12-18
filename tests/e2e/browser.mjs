import { chromium } from 'playwright'
import fs from 'node:fs'
const isolated = process.env.DELIVERY_FIXTURE === 'isolated'
export const web = 'http://127.0.0.1:' + (isolated ? 18083 : 18081)
export const consoleUrl = 'http://127.0.0.1:' + (isolated ? 18084 : 18082) + '/admin'
export const data = JSON.parse(fs.readFileSync('.local/baseline.json'))
export const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
export const browser = await chromium.launch({ channel: process.env.CHROME_CHANNEL || 'chrome', headless: true })
export async function session(i = 0, admin = false) {
  let context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
  const page = await context.newPage()
  page.setDefaultTimeout(15000)
  page.on('pageerror', (e) => console.error('UI', e.message.slice(0, 180)))
  page.on('response', (r) => {
    if (r.status() >= 400) console.log('HTTP', r.status(), r.url().split('?')[0].slice(0, 110))
  })
  let url = admin ? consoleUrl + '/login' : web + '/login'
  await page.goto(url)
  await page.locator('.login-form input').first().fill(users[i].username)
  await page.locator('.login-form input[type=password]').fill(users[i].password)
  await page.locator('.btn-login').click()
  await page.waitForURL((u) => !u.pathname.includes('login'))
  return page
}
