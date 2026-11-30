import { BufferAttribute, BufferGeometry, Group, Mesh, MeshBasicMaterial, type BatchedMesh } from 'three'
import { describe, expect, it } from 'vitest'
import { TerrainBatches } from './terrainBatches'

const ground = new MeshBasicMaterial()
const water = new MeshBasicMaterial({ transparent: true })

function faces(positions: Int16Array | Float32Array): BufferGeometry {
  const geometry = new BufferGeometry()
  geometry.setAttribute('position', new BufferAttribute(positions, 3))
  geometry.setIndex(new BufferAttribute(new Uint32Array(6), 1))
  return geometry
}

function tile(...meshes: Mesh[]): Group {
  const group = new Group()
  meshes.forEach((mesh) => group.add(mesh))
  return group
}

function batchesIn(batches: TerrainBatches): BatchedMesh[] {
  const found: BatchedMesh[] = []
  batches.object.traverse((object) => {
    if ((object as BatchedMesh).isBatchedMesh) {
      found.push(object as BatchedMesh)
    }
  })
  return found
}

describe('TerrainBatches', () => {
  it('draws the meshes of every tile that share a material and layout in one batch', () => {
    const batches = new TerrainBatches()
    batches.add(tile(new Mesh(faces(new Int16Array(12)), ground), new Mesh(faces(new Int16Array(12)), water)))
    batches.add(tile(new Mesh(faces(new Int16Array(12)), ground), new Mesh(faces(new Int16Array(12)), water)))
    expect(batchesIn(batches).map((batch) => batch.instanceCount)).toEqual([2, 2])
  })

  it('keeps geometries of different layouts apart', () => {
    const batches = new TerrainBatches()
    batches.add(tile(new Mesh(faces(new Int16Array(12)), ground)))
    batches.add(tile(new Mesh(faces(new Float32Array(12)), ground)))
    expect(batchesIn(batches)).toHaveLength(2)
  })

  it('leaves out meshes with nothing to draw', () => {
    const batches = new TerrainBatches()
    const empty = new BufferGeometry()
    empty.setAttribute('position', new BufferAttribute(new Int16Array(0), 3))
    empty.setIndex(new BufferAttribute(new Uint32Array(0), 1))
    expect(batches.add(tile(new Mesh(empty, water))).parts).toHaveLength(0)
  })

  it('places a mesh where it stands in its tile', () => {
    const batches = new TerrainBatches()
    const mesh = new Mesh(faces(new Int16Array(12)), ground)
    mesh.position.set(16, -64, 32)
    const [part] = batches.add(tile(mesh)).parts
    const { batch, geometry } = part.geometry
    expect(batch.mesh.getMatrixAt(geometry.instance, mesh.matrix.clone()).elements.slice(12, 15)).toEqual([16, -64, 32])
  })

  it('takes a tile out of its batches', () => {
    const batches = new TerrainBatches()
    const kept = tile(new Mesh(faces(new Int16Array(12)), ground))
    batches.add(kept)
    batches.remove(batches.add(tile(new Mesh(faces(new Int16Array(12)), ground))))
    expect(batchesIn(batches).map((batch) => batch.instanceCount)).toEqual([1])
  })
})
