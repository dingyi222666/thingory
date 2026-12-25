/**
 * yazl / yauzl 的最小环境类型声明（两包均为纯 JS、不自带 .d.ts；
 * 约束不允许新增 @types 依赖，这里只声明本插件用到的 API 面）。
 */
declare module 'yazl' {
  import type { Readable } from 'node:stream'

  export interface ZipFileOptions {
    mtime?: Date
    compress?: boolean
    forceZip64Format?: boolean
  }

  export class ZipFile {
    outputStream: Readable
    addBuffer(data: Buffer | Uint8Array, metadataPath: string, options?: ZipFileOptions): void
    addFile(realPath: string, metadataPath: string, options?: ZipFileOptions): void
    addReadStream(inputStream: Readable, metadataPath: string, options?: ZipFileOptions): void
    end(options?: { forceZip64Format?: boolean }, calculatedTotalSizeCallback?: (totalSize: number) => void): void
  }
}

declare module 'yauzl' {
  import type { EventEmitter } from 'node:events'
  import type { Readable } from 'node:stream'

  export interface Entry {
    fileName: string
    uncompressedSize: number
    compressedSize: number
  }

  export interface ZipFile extends EventEmitter {
    readEntry(): void
    openReadStream(entry: Entry, callback: (err: Error | null, stream?: Readable) => void): void
    openReadStreamPromise(entry: Entry, options?: unknown): Promise<Readable>
    close(): void
  }

  export interface FromBufferOptions {
    lazyEntries?: boolean
    decodeStrings?: boolean
    validateEntrySizes?: boolean
    strictFileNames?: boolean
    autoClose?: boolean
  }

  export function fromBufferPromise(buffer: Buffer, options?: FromBufferOptions): Promise<ZipFile>
}
