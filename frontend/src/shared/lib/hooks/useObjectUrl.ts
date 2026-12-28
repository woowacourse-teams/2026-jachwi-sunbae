import { useEffect, useState } from 'react';

export const useObjectUrl = (file: Blob) => {
  const [url, setUrl] = useState<string>();

  useEffect(() => {
    const source = URL.createObjectURL(file);
    setUrl(source);
    return () => URL.revokeObjectURL(source);
  }, [file]);

  return url;
};
