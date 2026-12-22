import { fireEvent, render, screen } from '@testing-library/react';
import { expect, it, vi } from 'vitest';

import PropertyForm from '@/features/property/ui/property-form/PropertyForm';

it.each(['-1', '1e3', '', '0', '1,000'])('수정 화면의 금액 %s는 입력 검증을 통과해야만 제출된다', (depositAmount) => {
  const onSubmit = vi.fn();
  const initialValues = { name: '집', depositAmount, monthlyRentAmount: '55', discoverySource: '' };
  render(
    <PropertyForm
      initialValues={initialValues}
      submitLabel="저장"
      isSubmitting={false}
      mutationError={null}
      variant="detail"
      onSubmit={onSubmit}
    />,
  );
  fireEvent.click(screen.getByRole('button', { name: '저장' }));
  if (depositAmount === '0' || depositAmount === '1,000') {
    expect(onSubmit).toHaveBeenCalledWith(
      expect.objectContaining({ depositAmount: depositAmount === '0' ? 0 : 10000000, monthlyRentAmount: 550000 }),
      initialValues,
    );
  } else expect(onSubmit).not.toHaveBeenCalled();
});
