// @vitest-environment node
import { mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { brotliDecompressSync, gunzipSync } from 'node:zlib';
import { afterEach, expect, it } from 'vitest';

const require = createRequire(import.meta.url);
const webpack = require('webpack');
const { PrecompressedAssetsPlugin } = require('../../webpack/webpack-plugins.cjs');

let directory = '';

afterEach(() => {
  if (directory) rmSync(directory, { recursive: true, force: true });
});

const build = (filename: string) =>
  new Promise<string>((resolve, reject) => {
    directory = mkdtempSync(path.join(tmpdir(), 'precompressed-'));
    const entry = path.join(directory, 'entry.js');
    writeFileSync(entry, `console.log(${JSON.stringify('자취선배 '.repeat(200))});`);
    webpack(
      {
        mode: 'production',
        context: directory,
        entry,
        output: { path: path.join(directory, 'dist'), filename },
        plugins: [new PrecompressedAssetsPlugin()],
      },
      (error: Error | null, stats: { hasErrors: () => boolean; toString: () => string } | undefined) => {
        if (error) reject(error);
        else if (!stats || stats.hasErrors()) reject(new Error(stats?.toString() ?? 'no stats'));
        else resolve(path.join(directory, 'dist'));
      },
    );
  });

it('해시 붙은 js는 최종 내용 그대로 풀리는 .br과 .gz를 함께 만든다', async () => {
  const dist = await build('[name].[contenthash].js');
  const script = readdirSync(dist).find((name) => /^main\.[0-9a-f]{12,}\.js$/.test(name));
  expect(script).toBeDefined();
  const original = readFileSync(path.join(dist, `${script}`));
  expect(brotliDecompressSync(readFileSync(path.join(dist, `${script}.br`)))).toEqual(original);
  expect(gunzipSync(readFileSync(path.join(dist, `${script}.gz`)))).toEqual(original);
}, 30_000);

it('해시가 없는 파일은 압축 파일을 만들지 않는다', async () => {
  const dist = await build('[name].js');
  expect(readdirSync(dist).sort()).toEqual(['main.js']);
}, 30_000);
