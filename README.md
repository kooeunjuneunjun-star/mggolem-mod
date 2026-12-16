# Machine Gun Iron Golem (Fabric, Minecraft 1.21.4)

철골렘이 반경 24블록 안의 주민을 초당 10발로 사격합니다.

## 빌드
JDK 21 필요.
    gradle wrapper --gradle-version 8.12   # 최초 1회 (gradlew 가 없다면)
    ./gradlew build                        # Windows: gradlew.bat build
결과물: build/libs/machine-gun-iron-golem-1.0.0.jar  (-sources.jar 는 올리지 않아도 됨)

## 사용
Fabric Loader 0.16+ 와 Fabric API 필요. 명령어: /mggolem on | off (OP 권한)

## 조절
MGGolemMod.java 상단의 RANGE / DAMAGE / FIRE_INTERVAL 수정.

## 총 모델
- 모델 파일: src/main/resources/assets/mggolem/models/item/machine_gun.json (바닐라 텍스처 사용)
- 서버 쪽에서 아이템 디스플레이 엔티티로 골렘 앞에 총을 띄웁니다. 모드를 클라이언트에도 설치해야 총이 보입니다.
- 총이 반대로 보이면 MGGolemMod.java 의 MODEL_YAW_OFFSET 을 180f 로 바꾸세요.

## GitHub Actions 로 빌드 (PC 설치 불필요)
1. GitHub 에 새 저장소를 만들고 이 폴더 내용을 전부 업로드(.github 폴더 포함)
2. Actions 탭 → build 실행이 끝나면 Artifacts 에서 machine-gun-iron-golem-jar 다운로드(zip 안에 jar)
