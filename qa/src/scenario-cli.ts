import { spawnSync } from "node:child_process";
import { resolve } from "node:path";

import { loadScenarioCatalog, resolveScenarioSelection } from "./scenario-catalog";

const QA_DIR = resolve(__dirname, "..");

const run = (command: string | undefined, args: readonly string[]): number => {
  if (command === "list" && args.length === 0) {
    console.log(JSON.stringify(loadScenarioCatalog(), null, 2));
    return 0;
  }

  if (command !== "run") {
    console.error("사용법: npm run scenarios -- list | run [--list] <Scenario ID>...");
    return 1;
  }

  const selection = resolveScenarioSelection(loadScenarioCatalog(), {
    scenarioIds: args.filter((arg) => arg !== "--list"),
  });
  if (!selection.ok) {
    for (const error of selection.errors) console.error(error);
    return 1;
  }

  const filters = selection.testPaths.map((path) => {
    const absolutePath = resolve(QA_DIR, "..", path);
    return `^${absolutePath.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}$`;
  });
  const result = spawnSync(
    process.execPath,
    [require.resolve("@playwright/test/cli"), "test", ...(args.includes("--list") ? ["--list"] : []), ...filters],
    { cwd: QA_DIR, stdio: "inherit" },
  );
  if (result.error) {
    console.error(result.error.message);
    return 1;
  }
  return result.status ?? 1;
};

const [, , command, ...args] = process.argv;
process.exitCode = run(command, args);
