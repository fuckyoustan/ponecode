import { NodeServices } from "@effect/platform-node"
import { LayerNode } from "@opencode/util/effect/layer-node"
import { Global } from "@opencode/util/global"
import { AppProcess } from "@opencode/util/process"
import { Effect } from "effect"
import { HttpServer } from "effect/http"
import { randomBytes } from "node:crypto"
import path from "node:path"

const program = Effect.scoped(Effect.gen(function* () {
  const global = yield* Global.Service
  const password = process.env.PONECODE_PASSWORD || randomBytes(24).toString("base64url")
  const hostname = process.env.PONECODE_HOST || "127.0.0.1"
  const rawPort = process.env.PONECODE_PORT
  const port = rawPort === undefined || rawPort === "" ? 4096 : Number(rawPort)

  const { start } = yield* Effect.promise(() => import("@opencode/server/process"))

  const server = yield* start(
    {
      app: { name: "ponecode", version: "0.1.0", channel: "dev" },
      hostname,
      port,
      password,
      database: { path: path.join(global.data, "opencode.db") },
      pty: {},
      simulation: false,
      models: { fetch: process.env.PONECODE_OFFLINE ? false : true },
      config: { project: false, claude: false },
      instructions: { claude: false },
      fs: { filewatcher: false, fff: false },
    },
    undefined,
    undefined,
    () => [],
  )

  const url = HttpServer.formatAddress(server.address)
  console.log("PONECODE_READY " + JSON.stringify({ url }))
  yield* Effect.never
}))

program
  .pipe(Effect.provide(LayerNode.compile(LayerNode.group([Global.node, AppProcess.node]))))
  .pipe(Effect.provide(NodeServices.layer))
  .pipe(Effect.runPromise)
  .catch((error) => {
    console.error("PONECODE_FAILED", error)
    process.exit(1)
  })
