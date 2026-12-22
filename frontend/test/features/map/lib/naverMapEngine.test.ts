import { afterEach, expect, it, vi } from 'vitest';

import { naverEngine } from '@/features/map/lib/naverMapEngine';

const previous = Object.getOwnPropertyDescriptor(window, 'naver');
afterEach(() => {
  if (previous) Object.defineProperty(window, 'naver', previous);
  else delete window.naver;
  document.querySelector('script[data-jachwi-naver-map]')?.remove();
});
const mockSdk = () => {
  const Map = vi.fn(function (_container: HTMLElement, _options: Record<string, unknown>) {
    return {};
  });
  Object.defineProperty(window, 'naver', {
    configurable: true,
    value: {
      maps: {
        Map,
        LatLng: class {
          constructor(
            public latitude: number,
            public longitude: number,
          ) {}
        },
        LatLngBounds: class {},
      },
    },
  });
  return Map;
};
it('스타일을 지정한 지도만 GL과 스타일 ID를 사용한다', () => {
  const Map = mockSdk();
  naverEngine('test', 'dark-style').createMap(document.createElement('div'), { latitude: 37.5, longitude: 127 }, 6);
  expect(Map.mock.calls[0][1]).toMatchObject({ gl: true, customStyleId: 'dark-style', zoom: 14 });
});
it('가장 가까운 단계(1)보다 더 확대하지 못하게 최대 확대를 19로 막는다', () => {
  const Map = mockSdk();
  const engine = naverEngine('test');
  engine.createMap(document.createElement('div'), { latitude: 37.5, longitude: 127 }, 1);
  expect(Map.mock.calls[0][1]).toMatchObject({ maxZoom: 19, zoom: 19 });
  // 단계 0처럼 더 가까운 값을 줘도 네이버 기본 타일이 없는 20 이상으로 가지 않는다.
  engine.createMap(document.createElement('div'), { latitude: 37.5, longitude: 127 }, 0);
  expect(Map.mock.calls[1][1]).toMatchObject({ zoom: 19 });
});
it('기존 지도는 GL과 스타일 옵션 없이 생성한다', () => {
  const Map = mockSdk();
  naverEngine('test').createMap(document.createElement('div'), { latitude: 37.5, longitude: 127 }, 6);
  expect(Map.mock.calls[0][1]).not.toHaveProperty('gl');
  expect(Map.mock.calls[0][1]).not.toHaveProperty('customStyleId');
});
it('엔진에는 줄였다가 옮기고 다시 확대하는 비행 이동(animateView)이 없고, 한 번에 옮기는 moveView만 있다', () => {
  const engine = naverEngine('test');
  expect(engine).not.toHaveProperty('animateView');
  expect(typeof engine.moveView).toBe('function');
});
it('SDK 로딩 주소에는 GL 서브모듈이 포함된다', async () => {
  delete window.naver;
  const loading = naverEngine('test').load();
  const script = document.querySelector<HTMLScriptElement>('script[data-jachwi-naver-map]');
  expect(script).not.toBeNull();
  expect(new URL(script!.src).searchParams.get('submodules')).toBe('gl');
  mockSdk();
  const finished = vi.fn();
  void loading.then(finished);
  script!.dispatchEvent(new Event('load'));
  await Promise.resolve();
  expect(finished).not.toHaveBeenCalled();
  expect(new URL(script!.src).searchParams.get('callback')).toBe('jachwiNaverSdkReady');
  window.jachwiNaverSdkReady?.();
  await loading;
});

it('ready 이후 인증 실패가 도착하면 다음 지도 로드를 거절한다', async () => {
  vi.resetModules();
  const { naverEngine: isolatedEngine } = await import('@/features/map/lib/naverMapEngine');
  delete window.naver;
  const loading = isolatedEngine('test').load();
  mockSdk();
  window.jachwiNaverSdkReady?.();
  await loading;
  window.navermap_authFailure?.();
  await expect(isolatedEngine('test').load()).rejects.toThrow('인증에 실패');
});

const isolatedModule = async () => {
  vi.resetModules();
  delete window.naver;
  return import('@/features/map/lib/naverMapEngine');
};
const scripts = () => document.querySelectorAll('script[data-jachwi-naver-map]');
const preloads = () => [...document.querySelectorAll<HTMLLinkElement>('link[rel="preload"][as="script"]')];
afterEach(() => preloads().forEach((link) => link.remove()));

it('미리 받기는 SDK 두 파일을 받기만 하고 실행은 지도를 그릴 때 한다', async () => {
  const { naverEngine: isolatedEngine, preloadNaverSdk } = await isolatedModule();
  preloadNaverSdk('test');
  expect(preloads().map((link) => link.href)).toEqual([
    'https://oapi.map.naver.com/openapi/v3/maps.js?ncpKeyId=test&submodules=gl&callback=jachwiNaverSdkReady',
    'https://oapi.map.naver.com/openapi/v3/maps-gl.js',
  ]);
  expect(scripts()).toHaveLength(0);
  void isolatedEngine('test').load();
  // 지도가 붙이는 스크립트는 미리 받은 주소와 같아야 받아 둔 응답을 쓴다.
  expect(scripts()[0].getAttribute('src')).toBe(preloads()[0].href);
});

it('미리 받기를 여러 번 불러도 링크는 한 번만 넣는다', async () => {
  const { preloadNaverSdk } = await isolatedModule();
  preloadNaverSdk('test');
  preloadNaverSdk('test');
  expect(preloads()).toHaveLength(2);
});

it('Client ID가 없거나 SDK를 이미 받았으면 미리 받지 않는다', async () => {
  const { preloadNaverSdk } = await isolatedModule();
  preloadNaverSdk('');
  expect(preloads()).toHaveLength(0);
  mockSdk();
  preloadNaverSdk('test');
  expect(preloads()).toHaveLength(0);
});

it('인증 실패 뒤 기본 지도와 이미 받은 로드뷰를 모두 거절한다', async () => {
  const { naverEngine, loadNaverPanorama, isNaverSdkAvailable } = await isolatedModule();
  const loading = loadNaverPanorama('test');
  mockSdk();
  Object.assign(window.naver?.maps ?? {}, { Panorama: class {} });
  window.jachwiNaverSdkReady?.();
  await loading;
  expect(isNaverSdkAvailable()).toBe(true);
  window.navermap_authFailure?.();
  expect(isNaverSdkAvailable()).toBe(false);
  await expect(naverEngine('test').load()).rejects.toThrow('인증에 실패');
  await expect(loadNaverPanorama('test')).rejects.toThrow('인증에 실패');
});

it('기본 SDK 전송 실패는 대기자 모두에게 전달하고 다음 호출에서 다시 받는다', async () => {
  const { naverEngine } = await isolatedModule();
  const engine = naverEngine('test');
  const pending = Promise.allSettled([engine.load(), engine.load()]);
  expect(scripts()).toHaveLength(1);
  scripts()[0].dispatchEvent(new Event('error'));
  expect((await pending).map((result) => result.status)).toEqual(['rejected', 'rejected']);
  expect(scripts()).toHaveLength(0);
  const retry = engine.load();
  mockSdk();
  window.jachwiNaverSdkReady?.();
  await retry;
});

it.each(['before', 'after'])('로드뷰 load 전후의 인증 실패가 성공으로 바뀌지 않는다 (%s)', async (timing) => {
  const { loadNaverPanorama } = await isolatedModule();
  const loading = loadNaverPanorama('test');
  mockSdk();
  window.jachwiNaverSdkReady?.();
  await Promise.resolve();
  const script = document.querySelector('script[src$="maps-panorama.js"]');
  expect(script).not.toBeNull();
  if (timing === 'before') window.navermap_authFailure?.();
  Object.assign(window.naver?.maps ?? {}, { Panorama: class {} });
  script?.dispatchEvent(new Event('load'));
  if (timing === 'after') window.navermap_authFailure?.();
  script?.remove();
  await expect(loading).rejects.toThrow('인증에 실패');
  await expect(loadNaverPanorama('test')).rejects.toThrow('인증에 실패');
});
