import { css, cx } from '@emotion/css';

import { describeAdminError, fetchAdminMembers, fetchAdminSummary } from '@/features/admin/api/adminApi';
import { useAdminQuery } from '@/features/admin/api/useAdminQuery';
import { Button } from '@/shared/ui/button/Button';
import QueryState from '@/shared/ui/query-state/QueryState';

import { formatCount, Metric, metricGrid } from './AdminMetrics';

import * as layout from './AdminLayout.styles';

const formatDate = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
  timeStyle: 'medium',
});
const AdminServiceData = ({ onUnauthorized }: { onUnauthorized: () => void }) => {
  const summary = useAdminQuery(['summary'], fetchAdminSummary, onUnauthorized);
  const members = useAdminQuery(['members'], fetchAdminMembers, onUnauthorized);
  return (
    <div className={layout.stack}>
      <header className={cx(layout.row, layout.spaceBetween)}>
        <div>
          <h1>서비스 데이터</h1>
          {summary.dataUpdatedAt > 0 && (
            <p className={layout.subdued}>DB · {formatDate.format(summary.dataUpdatedAt)} KST</p>
          )}
        </div>
        <Button
          variant="secondary"
          isLoading={summary.isRefetching || members.isRefetching}
          onClick={() => {
            void summary.refetch();
            void members.refetch();
          }}
        >
          새로고침
        </Button>
      </header>
      <QueryState
        page={false}
        query={summary}
        loadingTitle="서비스 집계를 불러오는 중입니다."
        describeError={(error) => ({
          title: '서비스 집계를 불러오지 못했습니다.',
          description: describeAdminError(error),
          canRetry: true,
        })}
      >
        {(data) => (
          <section className={metricGrid} aria-label="서비스 집계">
            <Metric label="전체 활성 계정" value={formatCount(data.activeAccounts)} context="익명 계정 포함" />
            <Metric
              label="오늘 신규 활성 계정"
              value={formatCount(data.newAccountsToday)}
              context="KST 오늘 00:00 이후 생성"
            />
            <Metric
              label="전체 활성 매물"
              value={formatCount(data.activeProperties)}
              context="활성 계정 소유 · 삭제 제외"
            />
          </section>
        )}
      </QueryState>
      <section className={cx(layout.panel, layout.stack)} aria-label="최근 가입 회원">
        <div>
          <h2>최근 가입 회원</h2>
          <p className={layout.subdued}>활성 회원 최근 20명 · 활성 매물에 속한 활성 사진만 집계</p>
        </div>
        <QueryState
          page={false}
          query={members}
          loadingTitle="회원 목록을 불러오는 중입니다."
          describeError={(error) => ({
            title: '회원 목록을 불러오지 못했습니다.',
            description: describeAdminError(error),
            canRetry: true,
          })}
        >
          {(data) =>
            data.length === 0 ? (
              <p>조회된 회원이 없습니다.</p>
            ) : (
              <div className={layout.tableScroll}>
                <table className={table}>
                  <thead>
                    <tr>
                      <th scope="col">회원 ID</th>
                      <th scope="col">가입 시각 (KST)</th>
                      <th scope="col">활성 매물</th>
                      <th scope="col">활성 사진</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.map((member) => (
                      <tr key={member.memberId}>
                        <th scope="row">{member.memberId}</th>
                        <td>
                          <time dateTime={member.createdAt}>{formatDate.format(new Date(member.createdAt))}</time>
                        </td>
                        <td>{formatCount(member.activeProperties)}</td>
                        <td>{formatCount(member.activePhotos)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )
          }
        </QueryState>
      </section>
    </div>
  );
};
const table = css`
  & :is(td, th):nth-last-child(-n + 2) {
    text-align: right;
  }
`;
export default AdminServiceData;
