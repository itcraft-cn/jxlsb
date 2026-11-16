package cn.itcraft.jxlsb.memory;

import cn.itcraft.jxlsb.spi.AllocatorProvider;
import cn.itcraft.jxlsb.spi.impl.MemorySegmentAllocatorProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.ServiceLoader;

/**
 * 内存分配器工厂（Multi-Release JAR 覆盖层，JDK 25+）
 *
 * <p>本类位于 {@code META-INF/versions/25}，仅在 JDK 25+ 的运行时生效，
 * 用于替代基础层（Java 8 字节码）中的同名实现。
 *
 * <p>除了保留 {@link ServiceLoader} 扩展点外，本实现显式注册
 * {@link MemorySegmentAllocatorProvider}（优先级 20），从而在 JDK 25+
 * 环境中稳定选用 Foreign Memory API。若用户提供的 Provider 优先级更高，
 * 仍可覆盖默认选择。
 *
 * <p>之所以不依赖覆盖层的 {@code META-INF/services} 资源：JDK 在 classpath
 * 场景下对版本化资源（META-INF/versions/N 下的资源）的可见性并不一致，
 * 而版本化类替换是 Multi-Release JAR 规范保证的行为。
 *
 * @author AI架构师
 * @since 1.3.0
 */
public final class AllocatorFactory {

    private static final Logger log = LoggerFactory.getLogger(AllocatorFactory.class);

    private static final AllocatorProvider DEFAULT_PROVIDER;

    static {
        DEFAULT_PROVIDER = loadBestProvider();
        log.info("Loaded allocator provider: {} with priority {}",
                DEFAULT_PROVIDER.getName(), DEFAULT_PROVIDER.getPriority());
    }

    private static AllocatorProvider loadBestProvider() {
        AllocatorProvider best = new MemorySegmentAllocatorProvider();

        for (AllocatorProvider provider : ServiceLoader.load(AllocatorProvider.class)) {
            if (provider.getPriority() > best.getPriority()) {
                best = provider;
            }
        }

        return best;
    }

    /**
     * 创建默认内存分配器
     */
    public static OffHeapAllocator createDefaultAllocator() {
        return DEFAULT_PROVIDER.createAllocator();
    }

    /**
     * 获取默认提供者
     */
    public static AllocatorProvider getDefaultProvider() {
        return DEFAULT_PROVIDER;
    }

    private AllocatorFactory() {
    }
}
