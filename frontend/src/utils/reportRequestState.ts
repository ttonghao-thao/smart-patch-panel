export interface ReportRequestSnapshot {
  type: string;
  label: string;
  semantics: string;
  params: { keyword?: string; startDate?: string; endDate?: string };
}

export function sameReportRequest(left?: ReportRequestSnapshot, right?: ReportRequestSnapshot) {
  if (!left || !right) return left === right;
  return JSON.stringify(left) === JSON.stringify(right);
}

export function createLatestRequestGuard() {
  let latest = 0;
  return {
    start() {
      latest += 1;
      return latest;
    },
    isLatest(requestId: number) {
      return requestId === latest;
    }
  };
}
