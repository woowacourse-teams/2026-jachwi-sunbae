# 개발 환경 배포

[Release development](../../../.github/workflows/release-dev.yml)는 `develop` push와 `DEV_DEPLOY_ENABLED=true`에서 실행한다. 백엔드·프론트엔드·Markdown 검사 성공 후 같은 커밋의 JAR와 웹 산출물을 dev S3에 올리고 SSM으로 dev EC2에 배포한다. 개발 EC2는 운영과 같은 릴리스 전환·복구 스크립트를 사용한다.

## 배포 전 준비

| 항목                   | 개발 환경                                                                                  |
| ---------------------- | ------------------------------------------------------------------------------------------ |
| AWS 계정 / 리전        | `370478231524` / `ap-northeast-2`                                                          |
| EC2 / EIP              | `i-03f524fad758784fd` / `43.200.39.182`                                                    |
| S3                     | `jachwi-sunbae-dev-370478231524`                                                           |
| 프론트엔드 / API       | `dev.jachwi-sunbae.kr` / `dev-api.jachwi-sunbae.kr`                                        |
| RDS / DB               | `jachwi-sunbae-dev-db.c30280sa2kfd.ap-northeast-2.rds.amazonaws.com` / `jachwi_sunbae_dev` |
| DB 앱 계정 / 보관 위치 | `jachwi_dev_app` / Secrets Manager의 `jachwi-sunbae/dev/db/app`                            |

1. SSM으로 **개발 EC2**에 연결하고 검토한 checkout에서 `sudo bash deploy/bootstrap.sh dev`를 실행한다. 서버에 dev 환경, Nginx 가상 호스트, Spring `dev` 프로필과 `127.0.0.1:8080` 리스너를 설정한다. 환경이 기록된 서버에서 다른 환경을 지정하면 설치 전에 실패한다. bootstrap을 다시 실행하면 기존 Nginx 설정과 HTTPS 설정을 보존한다.
2. `/etc/jachwi-sunbae/app.env`를 `root:root`, `0600`으로 설치한다. `DB_HOST`에는 dev RDS 주소, `DB_PASSWORD`에는 dev 앱 계정 비밀번호를 넣고 개발용 `JWT_SECRET`을 준비한다. `DB_PORT`, `DB_NAME`, `DB_USERNAME`의 기본값은 각각 `3306`, `jachwi_sunbae_dev`, `jachwi_dev_app`이다. OAuth와 지도 API를 확인할 때는 dev용 자격 증명과 리다이렉트 URI를 사용한다. 서버 비밀값은 EC2의 환경 파일에서 관리한다.
3. dev에서 푸시를 검증할 때는 dev Firebase 서비스 계정 파일을 `/etc/jachwi-sunbae/firebase/service-account.json`에 두고 `FIREBASE_PROJECT_ID`와 `WEATHER_NOTIFICATION_ENABLED=true`를 설정한다. 첫 기동에서 Flyway가 dev DB에 마이그레이션을 적용한다.
4. 아래 GitHub Actions Variables와 Naver Maps의 dev 웹 서비스 URL을 준비한다. 배포 여부와 시점을 확인한 뒤 `DEV_DEPLOY_ENABLED`를 켜고 다음 `develop` 병합에서 첫 배포를 확인한다.

| GitHub Variable             | 값                                                                    |
| --------------------------- | --------------------------------------------------------------------- |
| `DEV_AWS_ROLE_ARN`          | `arn:aws:iam::370478231524:role/jachwi-sunbae-dev-github-deploy-role` |
| `DEV_EC2_INSTANCE_ID`       | `i-03f524fad758784fd`                                                 |
| `DEV_S3_BUCKET`             | `jachwi-sunbae-dev-370478231524`                                      |
| `DEV_NAVER_MAP_CLIENT_ID`   | `https://dev.jachwi-sunbae.kr`을 등록한 Naver Maps 공개 Client ID     |
| `DEV_POSTHOG_PROJECT_TOKEN` | dev 분석을 수집할 때 지정하는 공개 프로젝트 토큰                      |
| `DEV_DEPLOY_ENABLED`        | 첫 배포 준비가 완료된 뒤 `true`로 설정                                |

dev OIDC 역할은 이 저장소의 `refs/heads/develop` Subject를 신뢰한다. 배포 job은 dev 역할·EC2·S3 값이 모두 일치한 뒤 AWS에 인증한다. 산출물 업로드는 dev S3의 `deploy/*`, SSM 명령 실행은 dev EC2로 제한한다. 서버도 설치 환경과 요청 대상이 일치해야 산출물을 내려받는다.

## 첫 배포 검증

GitHub Actions에서 `Deploy development` 성공을 확인하고, dev EC2에서 백엔드 health와 프론트·백엔드 커밋을 대조한다. dev Nginx는 DNS 전환 전에 로컬에서 확인할 수 있다.

```bash
curl -fsS http://127.0.0.1:8080/actuator/health
curl -fsS http://127.0.0.1:8080/actuator/info
curl -fsS --resolve dev.jachwi-sunbae.kr:80:127.0.0.1 http://dev.jachwi-sunbae.kr/version.json
```

HTTPS를 적용한 뒤 두 dev 도메인으로 접속해서 로그인과 사진 업로드가 dev DB와 버킷을 사용하는지 확인한다. DB 마이그레이션을 포함한 복구 범위는 [롤백](rollback.md)을 따른다.
