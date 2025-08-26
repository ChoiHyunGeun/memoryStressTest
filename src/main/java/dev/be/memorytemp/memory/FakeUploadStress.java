package dev.be.memorytemp.memory;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;

@Slf4j
@Component
public class FakeUploadStress {
    private final StressProperties props;
    private final TaskScheduler scheduler;
    private final List<byte[]> retained = new ArrayList<>();
    private Path baseDir;

    public FakeUploadStress(StressProperties props) {
        this.props = props;
        ThreadPoolTaskScheduler ts = new ThreadPoolTaskScheduler();
        ts.setPoolSize(1);
        ts.setThreadNamePrefix("stress-");
        ts.initialize();
        this.scheduler = ts;
    }

    @PostConstruct
    public void init() throws IOException {
        if (!props.isEnabled()) {
            log.info("Stress test disabled (stress.enabled=false)");
            return;
        }

        baseDir = (props.getBaseDir() == null || props.getBaseDir().isBlank())
                ? Path.of(System.getProperty("java.io.tmpdir"), "upload-stress")
                : Path.of(props.getBaseDir());

        Files.createDirectories(baseDir);
        log.info("Stress mode   : {}", props.getMethod());
        log.info("Chunk size    : {} MB", props.getChunkMb());
        log.info("Fixed rate    : {} ms", props.getFixedRateMs());
        log.info("Retain chunks : {}", props.isRetainChunks());
        log.info("Base dir      : {}", baseDir.toAbsolutePath());

        ScheduledFuture<?> f = scheduler.scheduleAtFixedRate(this::tick, props.getFixedRateMs());
        log.info("Stress scheduler started: {}", f != null);
    }

    private void tick() {
        try {
            switch (props.getMethod().toLowerCase()) {
                case "getbytes" -> simulateGetBytes();
                case "stream"   -> simulateStream();
                case "transfer" -> simulateTransfer();
                default         -> log.warn("Unknown method: {}", props.getMethod());
            }
        } catch (Throwable t) {
            log.error("Stress task error", t);
        }
    }

    /**
     * getBytes 시뮬레이션:
     * - 대용량 byte[]를 한 번에 생성(힙 사용 급증)
     * - 파일에 쓰면서도 (실제 getBytes + write) 같은 효과
     * - retainChunks=true면 힙에 보관하여 OOM 유도
     */
    private void simulateGetBytes() throws IOException {
        int size = props.getChunkMb() * 1024 * 1024;
        byte[] data = new byte[size]; // 힙에 올림
        // (선택) 내용 채우기: data[i] = (byte) i; // 굳이 필요 없음

        Path target = baseDir.resolve("GETBYTES_" + Instant.now().toEpochMilli() + ".bin");
        Files.write(target, data, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

        if (props.isRetainChunks()) {
            retained.add(data); // 참조 유지 → GC 불가 → 빠른 OOM
        }

        log.info("[getBytes] wrote={} MB | retainedChunks={} | file={}",
                props.getChunkMb(), retained.size(), target.getFileName());
    }

    /**
     * 스트리밍 시뮬레이션:
     * - 전체 byte[] 생성 없이 지정 크기 만큼을 읽는 가짜 InputStream
     * - 버퍼 단위로 파일에 씀 → 힙 사용은 버퍼 수준
     */
    private void simulateStream() throws IOException {
        long size = (long) props.getChunkMb() * 1024 * 1024;
        Path target = baseDir.resolve("STREAM_" + Instant.now().toEpochMilli() + ".bin");

        try (InputStream in = new SizedZeroInputStream(size);
             OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {

            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
        }
        log.info("[stream] wrote={} MB | file={}", props.getChunkMb(), target.getFileName());
    }

    /**
     * transferTo 시뮬레이션:
     * - (간접) 먼저 스트리밍으로 임시 파일 생성 후, 최종 파일로 원자 이동
     * - 실제 MultipartFile#transferTo가 내부에서 rename/copy 하는 효과와 유사
     */
    private void simulateTransfer() throws IOException {
        long size = (long) props.getChunkMb() * 1024 * 1024;
        Path tmp = Files.createTempFile(baseDir, "tmp_", ".part");
        Path target = baseDir.resolve("TRANSFER_" + Instant.now().toEpochMilli() + ".bin");

        try (InputStream in = new SizedZeroInputStream(size);
             OutputStream out = Files.newOutputStream(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {

            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
        }
        // 원자적 이동 시도(같은 파티션/FS면 rename 수준)
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
        log.info("[transfer] wrote={} MB | file={}", props.getChunkMb(), target.getFileName());
    }

    /**
     * 지정된 길이만큼 0을 내보내는 가짜 InputStream
     */
    static class SizedZeroInputStream extends InputStream {
        private long remaining;

        SizedZeroInputStream(long size) {
            this.remaining = size;
        }

        @Override
        public int read() {
            if (remaining <= 0) return -1;
            remaining--;
            return 0;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (remaining <= 0) return -1;
            int toRead = (int) Math.min(len, remaining);
            // 배열을 굳이 채울 필요는 없지만, 명시적으로 0으로 유지
            for (int i = 0; i < toRead; i++) b[off + i] = 0;
            remaining -= toRead;
            return toRead;
        }
    }
}
