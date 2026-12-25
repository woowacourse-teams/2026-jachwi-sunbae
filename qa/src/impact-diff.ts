import { execFileSync } from "node:child_process";
import { resolve } from "node:path";

const REPOSITORY_ROOT = resolve(__dirname, "../..");
const MAX_DIFF_BYTES = 32 * 1024 * 1024;

export type ChangedFile = {
  readonly status: string;
  readonly path: string;
  readonly previousPath?: string;
};

class NameStatusError extends Error {}

export const parseNameStatus = (output: string): ChangedFile[] => {
  if (output === "") return [];
  if (!output.endsWith("\0")) throw new NameStatusError("Git 변경 경로 출력이 NUL로 끝나지 않습니다.");
  const fields = output.slice(0, -1).split("\0");
  const changes: ChangedFile[] = [];
  for (let index = 0; index < fields.length;) {
    const status = fields[index++];
    const sourcePath = fields[index++];
    if (!/^(?:[ADMTUXB]|[MRC]\d{1,3})$/.test(status) || !sourcePath) {
      throw new NameStatusError("Git 변경 상태 또는 경로가 유효하지 않습니다.");
    }
    if (status.startsWith("R") || status.startsWith("C")) {
      const path = fields[index++];
      if (!path) throw new NameStatusError("이름 변경 또는 복사의 대상 경로가 누락됐습니다.");
      changes.push({ status, path, previousPath: sourcePath });
    } else {
      changes.push({ status, path: sourcePath });
    }
  }
  return changes;
};

const git = (...args: string[]): string =>
  execFileSync("git", args, { cwd: REPOSITORY_ROOT, encoding: "utf8", maxBuffer: MAX_DIFF_BYTES });

export const readImpactDiff = (baseRef: string, headRef: string) => {
  const base = git("rev-parse", "--verify", "--end-of-options", `${baseRef}^{commit}`).trim();
  const head = git("rev-parse", "--verify", "--end-of-options", `${headRef}^{commit}`).trim();
  const output = git(
    "diff",
    "--name-status",
    "-z",
    "--find-renames=50%",
    "--no-ext-diff",
    "--no-textconv",
    base,
    head,
    "--",
  );
  return { base, head, changes: parseNameStatus(output) };
};
