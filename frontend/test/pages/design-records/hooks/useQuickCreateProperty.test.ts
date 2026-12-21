import { renderHook } from '@testing-library/react';
import { expect, it, vi } from 'vitest';

import useQuickCreateProperty from '@/pages/design-records/hooks/useQuickCreateProperty';

const mutateAsync = vi.hoisted(() => vi.fn());
vi.mock('@/features/property/api/usePropertyMutations', () => ({
  useCreateProperty: () => ({ mutateAsync, isPending: false }),
}));

it.each(['saved', 'rejected', 'callback-error'])(
  '빠른 등록의 저장과 후속 처리 결과를 구분해 관찰한다 (%s)',
  async (scenario) => {
    const location = { latitude: 37, longitude: 127, address: '주소', roadAddress: '도로명', jibunAddress: null };
    if (scenario === 'rejected') mutateAsync.mockRejectedValueOnce(new Error('save'));
    else mutateAsync.mockResolvedValueOnce({ propertyId: 7 });
    const onCreated = vi.fn(() => {
      if (scenario === 'callback-error') throw new Error('view');
    });
    const onError = vi.fn();
    const { result } = renderHook(() => useQuickCreateProperty({ onCreated, onError }));
    result.current.create(location);
    await vi.waitFor(() => expect(scenario === 'saved' ? onCreated : onError).toHaveBeenCalled());
    expect(mutateAsync).toHaveBeenLastCalledWith(
      expect.objectContaining({
        address: '도로명',
        latitude: 37,
        longitude: 127,
        depositAmount: 0,
        monthlyRentAmount: 0,
      }),
    );
    if (scenario === 'rejected') expect(onCreated).not.toHaveBeenCalled();
    else expect(onCreated).toHaveBeenCalledWith(7, location);
    // 현재는 후속 처리 예외도 저장 실패로 알린다. 분리 후에는 rejected만 1회다.
    expect(onError).toHaveBeenCalledTimes(scenario === 'saved' ? 0 : 1);
  },
);
