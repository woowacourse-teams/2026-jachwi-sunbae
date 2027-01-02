import { readImpactDiff } from "./impact-diff";
import { selectImpact } from "./impact-selector";
import { loadScenarioCatalog } from "./scenario-catalog";

const [, , baseRef, headRef, ...extra] = process.argv;
if (baseRef === undefined || headRef === undefined || extra.length > 0) {
  console.error("사용법: npm run impact:select -- <base 커밋> <head 커밋>");
  process.exitCode = 1;
} else {
  const catalog = loadScenarioCatalog();
  if (catalog.issues.length > 0) {
    console.error(JSON.stringify({ message: "시나리오 카탈로그의 오류를 먼저 해결하세요.", issues: catalog.issues }));
    process.exitCode = 1;
  } else {
    const diff = readImpactDiff(baseRef, headRef);
    console.log(JSON.stringify({ ...diff, ...selectImpact(diff.changes, catalog.runnableIds) }, null, 2));
  }
}
