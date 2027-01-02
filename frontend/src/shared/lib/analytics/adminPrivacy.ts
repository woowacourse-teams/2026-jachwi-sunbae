import { ADMIN_PATH } from '@/shared/lib/navigation/appPaths';

export const isAdminPath = (path: string): boolean => {
  const segment = path.split(/[?#]/)[0].split('/')[1];
  if (!segment) return false;
  try {
    return '/' + decodeURIComponent(segment).toLowerCase() === ADMIN_PATH;
  } catch (error) {
    if (error instanceof URIError) return false;
    throw error;
  }
};

export const isAdminScreen = (): boolean => typeof window !== 'undefined' && isAdminPath(window.location.pathname);
