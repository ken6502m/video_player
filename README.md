# 동영상 플레이어

폴더 단위로 동영상을 재생하는 Android 앱입니다. (Android 7.0 이상) 화면 구성은 [오디오 플레이어](https://github.com/ken6502m/audio_player)와 같습니다.

## 기능

- 기본 폴더 지정, 내장 메모리와 SD 카드 폴더 탐색
- 고른 동영상부터 같은 폴더의 동영상을 이어서 재생 (전체 반복, 한 편 반복, 섞어 보기)
- 동영상마다 보던 위치를 기억해 이어 보기
- 동영상과 이름이 같은 smi, srt 자막 (UTF-8, UTF-16, CP949), 동영상에 들어 있는 자막
- 동영상 방향에 맞춘 전체 화면, 0.5~2배속, 왼쪽/오른쪽을 두 번 눌러 10초 이동

mp4, m4v, mov, 3gp, mkv, webm, avi, ts, flv, mpg 파일을 목록에 보여 줍니다. 영상과 소리는 기기에 내장된 디코더로 재생하므로 기기에 따라 DTS, AC-3 같은 소리나 일부 영상 형식은 재생되지 않을 수 있습니다.

## 빌드

JDK 17, Android SDK 36 이 필요합니다.

```
./gradlew assembleRelease
```

## 라이선스

직접 작성한 코드는 [MIT](LICENSE) 라이선스입니다. AndroidX, Jetpack Compose, Media3, Kotlin 은 Apache License 2.0 을 따릅니다.
