import { describe, expect, it } from 'vitest';

import { getPostHogOptions } from '@/shared/lib/analytics/posthog/configuration';
import { MY_FEEDBACK_PATH, MY_PATH } from '@/shared/lib/navigation/appPaths';

describe('의견 작성 화면 수집 제외', () => {
  it('의견 화면의 자동 수집과 재생 이벤트를 제외한다', () => {
    const beforeSend = getPostHogOptions('https://analytics.example.test', () => null).before_send;
    if (typeof beforeSend !== 'function') throw new Error('전송 필터를 찾지 못했습니다.');

    window.history.replaceState(null, '', MY_FEEDBACK_PATH);
    expect(
      beforeSend({ event: '$autocapture', properties: {}, uuid: 'aa1a7777-1111-4111-a111-a10000000000' }),
    ).toBeNull();
    expect(beforeSend({ event: '$snapshot', properties: {}, uuid: 'aa1a7777-1111-4111-a111-a10000000001' })).toBeNull();

    window.history.replaceState(null, '', MY_PATH);
    expect(
      beforeSend({ event: '$autocapture', properties: {}, uuid: 'aa1a7777-1111-4111-a111-a10000000000' }),
    ).not.toBeNull();
  });

  it('의견 API와 미리보기 주소를 네트워크 녹화에서 제외한다', () => {
    const mask = getPostHogOptions('https://analytics.example.test', () => null).session_recording
      ?.maskCapturedNetworkRequestFn;
    const timing = { entryType: 'resource', startTime: 0, duration: 0 };
    expect(mask?.({ ...timing, name: 'https://service.example.test/api/feedbacks' })).toBeNull();
    expect(mask?.({ ...timing, name: 'blob:https://service.example.test/preview' })).toBeNull();
    expect(mask?.({ ...timing, name: 'https://service.example.test/api/properties' })).not.toBeNull();
  });
});
