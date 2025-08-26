package dev.be.memorytemp.memory;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class MemoryLogger {
    @Scheduled(fixedRate = 3000)
    public void logMemory() {
        Runtime rt = Runtime.getRuntime();
        long total = rt.totalMemory();
        long free  = rt.freeMemory();
        long used  = total - free;
        long max   = rt.maxMemory();

        // 보기 좋게 구분선과 라벨 추가
        String msg = "\n================= [ JVM MEMORY STATUS ] =================\n" +
                String.format("  ▶ 총 메모리 (Total) : %s\n", toMB(total)) +
                String.format("  ▶ 사용중   (Used)  : %s (%.1f%% of Max)\n", toMB(used), (max > 0 ? (used * 100.0 / max) : 0.0)) +
                String.format("  ▶ 여유 메모리 (Free) : %s\n", toMB(free)) +
                String.format("  ▶ 최대 허용 (Max)   : %s\n", toMB(max)) +
                "========================================================\n";

        log.info(msg);
    }

    private String toMB(long bytes) {
        return String.format("%,d MB", bytes / (1024 * 1024));
    }
}
