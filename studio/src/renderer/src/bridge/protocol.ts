/** The bridge protocols this studio speaks. A server sends the one it speaks with its world. */
export const OLDEST_SUPPORTED_PROTOCOL = 1
export const NEWEST_SUPPORTED_PROTOCOL = 1
const PROTOCOL_OF_UNNUMBERED_SERVER = 1

/** Why this studio cannot open a server speaking the given protocol, naming the side to update; null when it can. */
export function protocolProblem(serverProtocol: number | undefined): string | null {
  const protocol = serverProtocol ?? PROTOCOL_OF_UNNUMBERED_SERVER
  if (protocol > NEWEST_SUPPORTED_PROTOCOL) {
    return 'This server needs a newer Iris Studio. Update the app to open it.'
  }
  if (protocol < OLDEST_SUPPORTED_PROTOCOL) {
    return 'This server runs an Iris too old for this studio. Update Iris on the server to open it.'
  }
  return null
}
