import { describe, expect, it } from 'vitest'
import { isCancelled } from './linkTransport'
import { RequestGate } from './requestGate'

function pending(): { promise: Promise<string>; finish(value: string): void } {
  let finish: (value: string) => void = () => {}
  const promise = new Promise<string>((resolve) => (finish = resolve))
  return { promise, finish }
}

describe('request gate', () => {
  it('runs no more tasks at once than its limit, and the next waiting one as each ends', async () => {
    const gate = new RequestGate(2)
    const tasks = [pending(), pending(), pending()]
    const started: number[] = []
    const answers = tasks.map((task, index) => gate.run(() => (started.push(index), task.promise)))
    await Promise.resolve()
    expect(started).toEqual([0, 1])

    tasks[0].finish('first')
    await answers[0]
    await Promise.resolve()
    expect(started).toEqual([0, 1, 2])
    tasks[1].finish('second')
    tasks[2].finish('third')
    expect(await Promise.all(answers)).toEqual(['first', 'second', 'third'])
  })

  it('never starts a task cancelled while it waits, and gives its turn to the next', async () => {
    const gate = new RequestGate(1)
    const holding = pending()
    const cancel = new AbortController()
    const started: string[] = []
    void gate.run(() => holding.promise)
    const cancelled = gate.run(async () => (started.push('cancelled'), 'never'), cancel.signal)
    const next = gate.run(async () => (started.push('next'), 'next'))

    cancel.abort()
    const failure = await cancelled.catch((error: unknown) => error)
    holding.finish('done')

    expect(await next).toBe('next')
    expect(isCancelled(failure)).toBe(true)
    expect(started).toEqual(['next'])
  })
})
