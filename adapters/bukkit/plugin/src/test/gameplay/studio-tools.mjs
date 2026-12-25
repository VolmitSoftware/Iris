import { readFile } from 'node:fs/promises'
import path from 'node:path'
import { packKey, exists, openStudio, closeStudio } from './studio-support.mjs'

export async function objectTools(context, fixture) {
  context.expect(fixture.state.studioCompleted, 'Complete the Studio acceptance phase before saving objects')
  const objectKey = 'acceptance-marker'
  const objectFile = path.join(fixture.pack, 'objects', `${objectKey}.iob`)
  context.expect(!(await exists(objectFile)), 'Object acceptance requires an unused marker object')
  let active
  try {
    active = await openStudio(context, fixture)
    await context.step('Select and save one real block through the Iris wand commands', async () => {
      await context.command('/minecraft:gamemode creative @s', /creative/i)
      await fixture.wait(() => context.bot.game.gameMode === 'creative', 'Creative mode did not reach the bot')
      context.bot.creative.startFlying()
      await context.command('/minecraft:tp @s 0.5 111 0.5', /Teleported/i)
      await fixture.wait(() => Math.abs(context.bot.entity.position.y - 111) < 0.1, 'Object selection position did not arrive')
      context.bot.creative.startFlying()
      await context.command('/minecraft:setblock 0 110 0 minecraft:diamond_block', /changed/i)
      await fixture.wait(() => context.bot.blockAt(context.bot.entity.position.clone().set(0, 110, 0))?.name === 'diamond_block', 'Selection block did not reach the bot')
      const existing = new Set(context.bot.inventory.items().map(item => item.slot))
      await context.command('/iris object wand')
      const wand = await fixture.wait(() => context.bot.inventory.items().find(item => !existing.has(item.slot)), 'The Iris wand was not received')
      await context.bot.equip(wand, 'hand')
      for (const corner of ['position1', 'position2']) {
        const before = JSON.stringify(context.bot.heldItem)
        await context.command(`/iris object ${corner}`)
        await fixture.wait(() => JSON.stringify(context.bot.heldItem) !== before, `${corner} did not update the wand selection`)
      }
      await context.command(`/iris object save ${objectKey} dimension=${packKey}`, /Successfully object to saved:/, 60000)
      context.expect((await readFile(objectFile)).length > 0, 'Object save produced an empty IOB')
      await context.command(`/iris object analyze ${objectKey}`, /Object Size: 1 \* 1 \* 1/, 10000)
    })
    await context.step('Paste the saved object and undo the actual block change', async () => {
      await context.command('/minecraft:tp @s 16.5 100 0.5', /Teleported/i)
      await fixture.wait(() => Math.abs(context.bot.entity.position.x - 16.5) < 0.1, 'Paste position did not arrive')
      context.bot.creative.startFlying()
      const target = context.bot.entity.position.clone().set(16.5, 96.5, 0.5)
      await fixture.wait(() => context.bot.blockAt(target), 'Paste target chunk did not arrive')
      await context.bot.lookAt(target, true)
      const placed = target.clone().set(16, 97, 0)
      context.expect(context.bot.blockAt(placed)?.name === 'air', 'Paste target was not empty')
      await context.command(`/iris object paste ${objectKey} scale=1`, /Placed/i, 30000)
      await fixture.wait(() => context.bot.blockAt(placed)?.name === 'diamond_block', 'Saved object did not become a real block')
      await context.command('/iris object undo', /Reverted 1.*pastes/i, 30000)
      await fixture.wait(() => context.bot.blockAt(placed)?.name === 'air', 'Undo did not restore the original air block')
      context.report.iris.object = { key: objectKey, saved: true, pasted: true, undone: true }
    })
  } finally {
    if (active) await closeStudio(context, fixture, active)
  }
}
