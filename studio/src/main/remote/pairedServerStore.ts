import { chmod, mkdir, readFile, writeFile } from 'node:fs/promises'
import { dirname } from 'node:path'
import type { PairedServerRecord } from './remoteServer'

const OWNER_ONLY = 0o600

/** The servers this app paired with, in one file only this user can read, since it holds their tokens. */
export class PairedServerStore {
  constructor(private readonly file: string) {}

  async load(): Promise<PairedServerRecord[]> {
    try {
      const saved: unknown = JSON.parse(await readFile(this.file, 'utf8'))
      return Array.isArray(saved) ? saved.filter(isRecord) : []
    } catch {
      return []
    }
  }

  async save(servers: PairedServerRecord[]): Promise<void> {
    await mkdir(dirname(this.file), { recursive: true })
    await writeFile(this.file, JSON.stringify(servers, null, 2), { mode: OWNER_ONLY })
    await chmod(this.file, OWNER_ONLY)
  }
}

function isRecord(value: unknown): value is PairedServerRecord {
  const record = value as PairedServerRecord
  return typeof record?.fingerprint === 'string' && typeof record.serverKey === 'string' && typeof record.token === 'string'
}
