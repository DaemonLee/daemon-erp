package com.daemon.erp.legacy;

import bsmf.MainFrame;
import com.daemon.erp.legacy.adapter.NativeSiteQueryAdapter;
import com.daemon.erp.legacy.context.LegacyContextNotInitializedException;
import com.daemon.erp.legacy.context.LegacyInstanceConfig;
import com.daemon.erp.legacy.context.LegacyRuntimeContext;
import com.daemon.erp.legacy.model.LegacyQueryResult;
import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 原生运行上下文、静态状态恢复与串行保护测试。
 */
class LegacyRuntimeContextTest {

    @TempDir
    Path tempDir;

    @Test
    void uninitializedContextRejectsNativeCall() throws Exception {
        LegacyRuntimeContext context = new LegacyRuntimeContext();
        NativeSiteQueryAdapter adapter = new NativeSiteQueryAdapter(context);
        try {
            LegacyContextNotInitializedException error = assertThrows(
                    LegacyContextNotInitializedException.class,
                    () -> adapter.findSite("1000"));
            assertTrue(error.getMessage().contains("未初始化"));
        } finally {
            context.close();
        }
    }

    @Test
    void onlyOneActiveContextIsAllowed() throws Exception {
        Path database = LegacyTestSupport.copyDatabase(tempDir);
        LegacyRuntimeContext first = new LegacyRuntimeContext();
        LegacyRuntimeContext second = new LegacyRuntimeContext();
        try {
            first.initialize(new LegacyInstanceConfig(database));
            assertTrue(first.isInitialized());
            assertThrows(IllegalStateException.class,
                    () -> second.initialize(new LegacyInstanceConfig(database)));
            assertFalse(second.isInitialized());
            assertTrue(first.isInitialized());
        } finally {
            second.close();
            first.close();
        }
    }

    @Test
    void staticStateIsRestoredAfterSuccessFailureAndClose() throws Exception {
        Path database = LegacyTestSupport.copyDatabase(tempDir);
        StaticState original = StaticState.capture();
        LegacyRuntimeContext context = new LegacyRuntimeContext();
        NativeSiteQueryAdapter adapter = new NativeSiteQueryAdapter(context);
        try {
            context.initialize(new LegacyInstanceConfig(database));

            assertEquals(LegacyQueryResult.Status.SUCCESS, adapter.findSite("1000").status());
            original.assertCurrent();

            assertThrows(IllegalStateException.class,
                    () -> context.call(() -> {
                        throw new IllegalStateException("native boom");
                    }));
            original.assertCurrent();

            assertEquals(LegacyQueryResult.Status.SUCCESS, adapter.findSite("1000").status());
            original.assertCurrent();
        } finally {
            context.close();
        }
        original.assertCurrent();
        assertFalse(context.isInitialized());
    }

    @Test
    void concurrentNativeCallsAreSerialized() throws Exception {
        Path database = LegacyTestSupport.copyDatabase(tempDir);
        StaticState original = StaticState.capture();
        LegacyRuntimeContext context = new LegacyRuntimeContext();
        NativeSiteQueryAdapter adapter = new NativeSiteQueryAdapter(context);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            context.initialize(new LegacyInstanceConfig(database));
            AtomicInteger active = new AtomicInteger();
            AtomicInteger maxActive = new AtomicInteger();
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    context.call(() -> {
                        int now = active.incrementAndGet();
                        maxActive.accumulateAndGet(now, Math::max);
                        try {
                            Thread.sleep(25);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } finally {
                            active.decrementAndGet();
                        }
                        return null;
                    });
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
            assertEquals(1, maxActive.get(), "原生调用必须串行执行，不能并发进入 MainFrame 上下文");

            List<Future<LegacyQueryResult<com.daemon.erp.legacy.model.LegacySite>>> queries = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                queries.add(pool.submit(() -> adapter.findSite("1000")));
            }
            for (Future<LegacyQueryResult<com.daemon.erp.legacy.model.LegacySite>> query : queries) {
                assertEquals(LegacyQueryResult.Status.SUCCESS, query.get(10, TimeUnit.SECONDS).status());
            }
        } finally {
            pool.shutdownNow();
            context.close();
        }
        original.assertCurrent();
    }

    @Test
    void invalidDatabaseConfigurationIsRejectedWithoutClaimingContext() throws Exception {
        Path missing = tempDir.resolve("missing.db");
        Path invalid = tempDir.resolve("invalid.db");
        Files.writeString(invalid, "not a sqlite file", StandardCharsets.UTF_8);
        LegacyRuntimeContext context = new LegacyRuntimeContext();
        try {
            assertThrows(IllegalArgumentException.class,
                    () -> context.initialize(new LegacyInstanceConfig(missing)));
            assertFalse(context.isInitialized());

            assertThrows(IllegalArgumentException.class,
                    () -> context.initialize(new LegacyInstanceConfig(invalid)));
            assertFalse(context.isInitialized());

            Path valid = LegacyTestSupport.copyDatabase(tempDir);
            context.initialize(new LegacyInstanceConfig(valid));
            assertTrue(context.isInitialized());
        } finally {
            context.close();
        }
    }

    private record StaticState(BasicDataSource dataSource, String url, String db, String user,
                               String pass, boolean remoteDB, boolean sshConnected) {

        static StaticState capture() {
            return new StaticState(MainFrame.ds, MainFrame.url, MainFrame.db, MainFrame.user,
                    MainFrame.pass, MainFrame.remoteDB, MainFrame.isSSHConnected);
        }

        void assertCurrent() {
            assertSame(dataSource, MainFrame.ds, "ds 必须恢复");
            assertEquals(url, MainFrame.url, "url 必须恢复");
            assertEquals(db, MainFrame.db, "db 必须恢复");
            assertEquals(user, MainFrame.user, "user 必须恢复");
            assertEquals(pass, MainFrame.pass, "pass 必须恢复");
            assertEquals(remoteDB, MainFrame.remoteDB, "remoteDB 必须恢复");
            assertEquals(sshConnected, MainFrame.isSSHConnected, "isSSHConnected 必须恢复");
        }
    }
}
