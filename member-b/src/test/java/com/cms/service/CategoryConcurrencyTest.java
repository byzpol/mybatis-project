package com.cms.service;

import com.cms.common.context.UserContext;
import com.cms.dto.CategorySortItem;
import com.cms.entity.Category;
import com.cms.mapper.CategoryMapper;
import com.cms.service.impl.CategoryServiceImpl;
import com.cms.mapper.CategoryAuditLogMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 并发与线程隔离测试。
 *
 * <p>验证多线程并发批量排序时更新不丢失、调用次数精确，
 * 以及 UserContext 基于 ThreadLocal 的用户隔离，防止线程复用串号。</p>
 */
@ExtendWith(MockitoExtension.class)
class CategoryConcurrencyTest {

    @Mock
    private CategoryMapper categoryMapper;

    @Mock
    private CategoryAuditLogMapper auditLogMapper;

    @InjectMocks
    private CategoryServiceImpl categoryService;

    private Category buildCategory() {
        Category c = new Category();
        c.setId(1L);
        c.setParentId(0L);
        c.setLevel(1);
        c.setStatus(2);
        return c;
    }

    @Test
    void concurrentBatchSort_shouldExecuteAllWithoutLoss() throws InterruptedException {
        int threads = 8;
        int itemsPerThread = 5;
        when(categoryMapper.selectById(any())).thenReturn(buildCategory());

        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                try {
                    start.await();
                    List<CategorySortItem> items = new ArrayList<>();
                    for (int i = 0; i < itemsPerThread; i++) {
                        CategorySortItem item = new CategorySortItem();
                        item.setId(1L);
                        item.setSortNo(i);
                        items.add(item);
                    }
                    categoryService.batchUpdateSort(items);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS), "并发任务未在限定时间内完成");
        pool.shutdown();

        // 并发更新总次数精确等于 线程数 * 每线程项数，无丢失
        verify(categoryMapper, times(threads * itemsPerThread)).updateById(any(Category.class));
    }

    @Test
    void userContext_shouldBeIsolatedAcrossThreads() throws InterruptedException {
        int n = 6;
        CountDownLatch done = new CountDownLatch(n);
        List<Long> observed = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(n);

        for (int i = 0; i < n; i++) {
            long uid = 1000L + i;
            pool.submit(() -> {
                try {
                    UserContext.set(uid, "user-" + uid);
                    assertEquals(uid, UserContext.getUserId());
                    observed.add(UserContext.getUserId());
                } finally {
                    UserContext.clear();
                    assertEquals(null, UserContext.getUserId());
                    done.countDown();
                }
            });
        }

        assertTrue(done.await(10, TimeUnit.SECONDS));
        pool.shutdown();

        assertEquals(n, observed.size());
        // 去重后数量不变，说明各线程用户互不串号
        assertEquals(n, new HashSet<>(observed).size());
    }
}
