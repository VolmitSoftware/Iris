import type { IpcMain, WebContents } from 'electron'
import type { PairedServer, RemoteAnswer, RemoteResult } from '../../shared/bridge'
import { decodePairingCode } from './pairingCode'
import { PairedServerStore } from './pairedServerStore'
import { pairWithServer, RemoteServer, type PairedServerRecord } from './remoteServer'
import type { LinkStream } from './linkTransport'

/** The servers paired over the network, and the IPC the page reaches them through. */
export class RemoteStudio {
  private readonly servers = new Map<string, RemoteServer>()
  private readonly streams = new Map<number, LinkStream>()
  private readonly fetches = new Map<number, AbortController>()
  private nextStreamId = 1
  private loaded: Promise<void> | null = null

  constructor(
    private readonly store: PairedServerStore,
    private readonly page: () => WebContents | null
  ) {}

  register(ipc: IpcMain): void {
    ipc.handle('studio:remote-pair', (_event, code: string) => this.pair(code))
    ipc.handle('studio:remote-servers', () => this.list())
    ipc.handle('studio:remote-forget', (_event, serverId: string) => this.forget(serverId))
    ipc.handle('studio:remote-worlds', (_event, serverId: string) => this.worlds(serverId))
    ipc.handle('studio:remote-fetch', (_event, serverId: string, world: string, endpoint: string, method: 'GET' | 'POST', body: unknown, requestId: number) =>
      this.fetch(serverId, world, endpoint, method, body, requestId)
    )
    ipc.on('studio:remote-cancel', (_event, requestId: number) => this.fetches.get(requestId)?.abort())
    ipc.handle('studio:remote-listen', (_event, serverId: string, world: string) => this.listen(serverId, world))
    ipc.on('studio:remote-unlisten', (_event, streamId: number) => this.unlisten(streamId))
  }

  private async pair(text: string): Promise<RemoteResult<PairedServer>> {
    try {
      await this.load()
      const record = await pairWithServer(decodePairingCode(text))
      this.servers.get(record.fingerprint)?.close()
      this.servers.set(record.fingerprint, new RemoteServer(record))
      await this.save()
      return { ok: true, value: shown(record) }
    } catch (failure) {
      return { ok: false, error: (failure as Error).message }
    }
  }

  private async list(): Promise<PairedServer[]> {
    await this.load()
    return [...this.servers.values()].map((server) => shown(server.record))
  }

  private async forget(serverId: string): Promise<void> {
    await this.load()
    this.servers.get(serverId)?.close()
    this.servers.delete(serverId)
    await this.save()
  }

  private async worlds(serverId: string): Promise<RemoteResult<string[]>> {
    try {
      return { ok: true, value: await (await this.server(serverId)).worlds() }
    } catch (failure) {
      return { ok: false, error: (failure as Error).message }
    }
  }

  // Registered before the first await, so a cancel the page sends right after asking still finds its request.
  private async fetch(serverId: string, world: string, endpoint: string, method: 'GET' | 'POST', body: unknown, requestId: number): Promise<RemoteAnswer> {
    const cancel = new AbortController()
    this.fetches.set(requestId, cancel)
    try {
      const server = await this.server(serverId)
      return await server.bridgeRequest(world, endpoint, method, body, cancel.signal)
    } finally {
      this.fetches.delete(requestId)
    }
  }

  /** Opens the world's events; they reach the page as studio:remote-event until studio:remote-closed. */
  private async listen(serverId: string, world: string): Promise<RemoteResult<number>> {
    const streamId = this.nextStreamId++
    try {
      const server = await this.server(serverId)
      const stream = await server.listen(world, {
        onEvent: (event) => this.page()?.send('studio:remote-event', streamId, event.name, event.data),
        onClosed: () => {
          this.streams.delete(streamId)
          this.page()?.send('studio:remote-closed', streamId)
        }
      })
      this.streams.set(streamId, stream)
      return { ok: true, value: streamId }
    } catch (failure) {
      return { ok: false, error: (failure as Error).message }
    }
  }

  private unlisten(streamId: number): void {
    this.streams.get(streamId)?.close()
    this.streams.delete(streamId)
  }

  private async server(serverId: string): Promise<RemoteServer> {
    await this.load()
    const server = this.servers.get(serverId)
    if (server === undefined) {
      throw new Error('That server is no longer paired')
    }
    return server
  }

  private load(): Promise<void> {
    this.loaded ??= this.store.load().then((records) => {
      for (const record of records) {
        this.servers.set(record.fingerprint, new RemoteServer(record))
      }
    })
    return this.loaded
  }

  private save(): Promise<void> {
    return this.store.save([...this.servers.values()].map((server) => server.record))
  }
}

function shown(record: PairedServerRecord): PairedServer {
  return { id: record.fingerprint, name: record.name }
}
