package umc.cockple.demo.domain.exercise.domain;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 운동 날짜와 시간은 시간대 정보 없이 한국 시간으로 저장된다.
 * 서버 JVM의 시간대와 무관하게 판정하려면, 운동 시간과 비교할 현재 시각은 여기에서 얻는다.
 */
public final class ExerciseClock {

    private static final ZoneId EXERCISE_ZONE = ZoneId.of("Asia/Seoul");

    private ExerciseClock() {
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(EXERCISE_ZONE);
    }
}
