/**
 * Java ↔ TypeScript protocol compatibility checks.
 *
 * These tests read the real Java sources and compare them with the mirrored constants. They live
 * under `src/main/net` (not `src/shared/protocol`) because they need `node:fs`; the shared folder
 * is also compiled for the renderer by `tsconfig.web.json`.
 *
 * The `/tmp` verification sandbox only receives a copy of `desktop/`, so the Java tree is absent
 * there and the checks skip. Set `NQ_REPO_ROOT` to the repository root to force them anywhere:
 *
 *   NQ_REPO_ROOT=$PWD bash desktop/scripts/verify-linux.sh protocol \
 *     npx vitest run src/main/net/protocol-compat.test.ts
 */

import { existsSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { MESSAGE_TYPES } from '@shared/protocol'

const MESSAGE_TYPE_JAVA = 'src/main/java/com/nihongoquest/common/protocol/MessageType.java'

function resolveRepoSibling(relativePath: string): string {
  const root = process.env.NQ_REPO_ROOT
  if (root !== undefined && root.length > 0) {
    return resolve(root, relativePath)
  }
  return fileURLToPath(new URL(`../../../../${relativePath}`, import.meta.url))
}

const messageTypeJavaPath = resolveRepoSibling(MESSAGE_TYPE_JAVA)
const javaAvailable = existsSync(messageTypeJavaPath)

function readJava(path: string): string {
  return readFileSync(path, 'utf8')
}

function readJavaMessageTypes(): string[] {
  const source = readJava(messageTypeJavaPath)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\/\/.*$/gm, '')
  const body = source.slice(source.indexOf('{') + 1, source.lastIndexOf('}'))
  return body
    .split(',')
    .map((entry) => entry.trim())
    .filter((entry) => /^[A-Z0-9_]+$/.test(entry))
}

describe('Java sources', () => {
  it('are readable when NQ_REPO_ROOT is set (otherwise the cross-checks skip)', () => {
    if (process.env.NQ_REPO_ROOT === undefined) {
      return
    }
    // Explicitly requested: fail loudly instead of silently skipping.
    expect(javaAvailable).toBe(true)
    expect(readJavaMessageTypes()).toHaveLength(76)
  })
})

describe('MessageType.java compatibility', () => {
  it('mirrors every constant in declaration order', () => {
    if (!javaAvailable) {
      // Sandbox without the Java tree: `message-types.test.ts` still pins the literal contract.
      return
    }
    expect(MESSAGE_TYPES).toEqual(readJavaMessageTypes())
  })
})
