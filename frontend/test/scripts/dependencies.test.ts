// @vitest-environment node
import { readFileSync } from 'node:fs';
import { posix } from 'node:path';
import ts from 'typescript';
import { expect, it } from 'vitest';

const layers = ['shared', 'features', 'pages', 'app'];

const inspect = (files: Map<string, string>) => {
  const errors: string[] = [];
  const graph = new Map<string, string[]>();
  for (const [file, source] of files) {
    const edges: string[] = [];
    graph.set(file, edges);
    const ast = ts.createSourceFile(file, source, ts.ScriptTarget.Latest);
    const from = layers.indexOf(file.split('/')[0]);
    const link = (node: ts.Node, eager: boolean) => {
      if (!ts.isStringLiteralLike(node)) return;
      const name = node.text;
      if (!name.startsWith('@/') && !name.startsWith('.')) return;
      const path = posix.normalize(name.startsWith('@/') ? name.slice(2) : posix.join(posix.dirname(file), name));
      const to = layers.indexOf(path.split('/')[0]);
      if (from >= 0 && to > from) errors.push(`reverse: ${file} -> ${path}`);
      if (!eager) return;
      if (/^features\/[^/]+\/(model|api)\//.test(file) && /^(shared|features\/[^/]+)\/ui(\/|$)/.test(path)) {
        errors.push(`ui: ${file} -> ${path}`);
      }
      const target = [path, path + '.ts', path + '.tsx', path + '/index.ts', path + '/index.tsx'].find((candidate) =>
        files.has(candidate),
      );
      if (target) edges.push(target);
    };
    const visit = (node: ts.Node) => {
      if (ts.isImportDeclaration(node)) {
        const clause = node.importClause;
        const names = clause?.namedBindings;
        const typesOnly =
          clause?.isTypeOnly ||
          (!clause?.name &&
            names &&
            ts.isNamedImports(names) &&
            names.elements.length > 0 &&
            names.elements.every((e) => e.isTypeOnly));
        link(node.moduleSpecifier, !typesOnly);
      } else if (ts.isExportDeclaration(node) && node.moduleSpecifier) {
        const names = node.exportClause;
        link(
          node.moduleSpecifier,
          !node.isTypeOnly &&
            !(
              names &&
              ts.isNamedExports(names) &&
              names.elements.length > 0 &&
              names.elements.every((e) => e.isTypeOnly)
            ),
        );
      } else if (
        ts.isCallExpression(node) &&
        node.expression.kind === ts.SyntaxKind.ImportKeyword &&
        node.arguments.length
      )
        link(node.arguments[0], false);
      else if (ts.isImportTypeNode(node) && ts.isLiteralTypeNode(node.argument)) link(node.argument.literal, false);
      ts.forEachChild(node, visit);
    };
    visit(ast);
  }
  const seen = new Set<string>();
  const stack: string[] = [];
  const walk = (file: string) => {
    const index = stack.indexOf(file);
    if (index >= 0) errors.push('cycle: ' + [...stack.slice(index), file].join(' -> '));
    if (seen.has(file)) return;
    seen.add(file);
    stack.push(file);
    graph.get(file)?.forEach(walk);
    stack.pop();
  };
  graph.forEach((_, file) => walk(file));
  return errors;
};

it('별칭과 상대 경로를 섞은 재수출 순환과 동적 역참조를 찾는다', () => {
  expect(
    inspect(
      new Map([
        ['features/a.ts', "export * from '@/features/b'"],
        ['features/b/index.ts', "import '../a'; import('../../pages/view')"],
      ]),
    ),
  ).toEqual([
    'reverse: features/b/index.ts -> pages/view',
    'cycle: features/a.ts -> features/b/index.ts -> features/a.ts',
  ]);
});
it('타입 전용 참조와 지연 로딩은 초기화 순환에서 제외한다', () => {
  expect(
    inspect(
      new Map([
        ['features/a.ts', "import './b'"],
        ['features/b.ts', "import { type A } from './a'; export type { B } from './a'; import('./a')"],
        ['pages/view.ts', "import '@/features/a'"],
      ]),
    ),
  ).toEqual([]);
});
it('기능 API와 모델은 화면 타입만 참조하고 화면 코드를 정적으로 가져오지 않는다', () => {
  expect(
    inspect(
      new Map([
        ['features/home/api/read.ts', "import type { View } from '@/shared/ui/error'; import '../ui/Card'"],
        ['features/home/model/item.ts', "export { Card } from '@/shared/ui/Card'"],
        ['features/home/ui/Card.tsx', "import '../model/item'"],
      ]),
    ),
  ).toEqual([
    'ui: features/home/api/read.ts -> features/home/ui/Card',
    'ui: features/home/model/item.ts -> shared/ui/Card',
  ]);
});

it('실제 소스가 레이어와 화면 경계를 지키고 정적 값 순환이 없다', () => {
  const paths = ts.sys.readDirectory('src', ['.ts', '.tsx'], ['**/*.d.ts', '**/*.stories.tsx']);
  const files = new Map(paths.map((path) => [path.slice(4), readFileSync(path, 'utf8')]));
  expect(files.has('main.tsx')).toBe(true);
  expect(inspect(files)).toEqual([]);
});
