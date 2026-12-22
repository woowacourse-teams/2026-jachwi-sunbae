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
    mutateAsync.mockClear();
    const location = { latitude: 37, longitude: 127, address: '주소', roadAddress: '도로명', jibunAddress: null };
    if (scenario === 'rejected') mutateAsync.mockRejectedValueOnce(new Error('save'));
    else mutateAsync.mockResolvedValueOnce({ propertyId: 7 });
    const onCreated = vi.fn(() => {
      if (scenario === 'callback-error') throw new Error('view');
    });
    const onDisplayError = vi.fn();
    const onError = vi.fn();
    const { result } = renderHook(() => useQuickCreateProperty({ onCreated, onError, onDisplayError }));
    const save = result.current.create(location);
    void result.current.create(location);
    await save;
    await vi.waitFor(() => expect(scenario === 'rejected' ? onError : onCreated).toHaveBeenCalled());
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
    expect(onError).toHaveBeenCalledTimes(scenario === 'rejected' ? 1 : 0);
    if (scenario === 'callback-error') expect(onDisplayError).toHaveBeenCalledWith(7);
    else expect(onDisplayError).not.toHaveBeenCalled();
    expect(mutateAsync).toHaveBeenCalledTimes(1);
    if (scenario === 'rejected') {
      mutateAsync.mockResolvedValueOnce({ propertyId: 8 });
      result.current.create(location);
      await vi.waitFor(() => expect(onCreated).toHaveBeenCalledWith(8, location));
    }
  },
);
