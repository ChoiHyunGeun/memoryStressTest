package dev.be.memorytemp.memory;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "stress")
public class StressProperties {
    private String method = "getBytes";
    private boolean enabled = true;
    private int chunkMb = 100;
    private long fixedRateMs = 3000L;
    private boolean retainChunks = true;
    private String baseDir = "";
}
