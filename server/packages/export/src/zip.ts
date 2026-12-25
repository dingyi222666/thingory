/**
 * Thingory export 插件 — zip 打包(yazl) / 解包(yauzl)。
 *
 * 选型说明：路由层直接 res.bytes(整包 Buffer)——@cordisjs/plugin-server 的 Response
 * 提供 bytes/json/text 等整块接口；yazl 的 outputStream 是 node Readable，若走流式需要
 * 转 web ReadableStream 再赋 res.body，多一层转换收益有限（个人物品库 zip 体量小），
 * 故导出侧整包缓冲，导入侧本来就必须有完整 Buffer 才能用 yauzl.fromBuffer。
 */
import { Readable } from 'node:stream'
import yazl from 'yazl'
import yauzl from 'yauzl'

export interface ZipEntry {
  /** zip 内路径，如 manifest.json / items.csv / images/{hash} */
  name: string
  data: Buffer
}

/** entries → zip 字节（DEFLATE） */
export function buildZip(entries: ZipEntry[]): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    try {
      const zip = new yazl.ZipFile()
      for (const { name, data } of entries) {
        zip.addBuffer(data, name)
      }
      const chunks: Buffer[] = []
      zip.outputStream.on('data', (chunk: Buffer) => chunks.push(chunk))
      zip.outputStream.on('error', reject)
      zip.outputStream.on('end', () => resolve(Buffer.concat(chunks)))
      zip.end()
    } catch (err) {
      reject(err)
    }
  })
}

/** zip 字节 → 成员表（跳过目录项；只取文件内容） */
export function readZipEntries(data: Buffer): Promise<Map<string, Buffer>> {
  return new Promise((resolve, reject) => {
    yauzl.fromBufferPromise(data, { lazyEntries: true }).then((zip) => {
      const out = new Map<string, Buffer>()
      const fail = (err: Error) => { try { zip.close() } catch { /* already closed */ } reject(err) }
      zip.on('error', fail)
      zip.on('entry', (entry: yauzl.Entry) => {
        if (entry.fileName.endsWith('/')) { zip.readEntry(); return } // 目录项
        zip.openReadStreamPromise(entry).then((rs) => {
          const chunks: Buffer[] = []
          rs.on('data', (c: Buffer) => chunks.push(c))
          rs.on('error', fail)
          rs.on('end', () => {
            out.set(entry.fileName, Buffer.concat(chunks))
            zip.readEntry()
          })
        }).catch(fail)
      })
      zip.on('end', () => { zip.close(); resolve(out) })
      zip.readEntry()
    }, reject)
  })
}

/** 条目名是否形如 images/{64位hex}（防止导入越权路径/奇怪文件名） */
export function parseImageEntryName(name: string): string | null {
  const m = /^images\/([0-9a-f]{64})$/i.exec(name)
  return m ? m[1].toLowerCase() : null
}
