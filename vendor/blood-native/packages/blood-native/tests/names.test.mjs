import './hooks.mjs'
import assert from 'node:assert/strict'
import { test } from 'node:test'

const { viewName } = await import('../src/fabric.ts')

test("a view of Expo's gets the number that Expo gives it after a reload", () => {
  assert.equal(viewName('ViewManagerAdapter_Dial'), 'ViewManagerAdapter_Dial')
  globalThis.expo = { __expo_app_identifier__: '2' }
  assert.equal(viewName('ViewManagerAdapter_Dial'), 'ViewManagerAdapter_Dial_2')
  assert.equal(viewName('Paragraph'), 'Paragraph')
})
