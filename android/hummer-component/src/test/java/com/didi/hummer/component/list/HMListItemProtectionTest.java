package com.didi.hummer.component.list;

import com.didi.hummer.core.engine.JSValue;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * List 条目持有的记账用例，覆盖 adapter.destroy 走的 releaseAll：
 * 记下几个条目，销毁时就要 unprotect 几次，一个都不能漏，也不能多。
 * adapter 不再额外 protect；引用来自 JSCallback.call 返回值的强引用。
 */
public class HMListItemProtectionTest {

    private static final class FakeValue implements java.lang.reflect.InvocationHandler {
        final AtomicInteger protects = new AtomicInteger();
        final AtomicInteger unprotects = new AtomicInteger();

        JSValue create() {
            return (JSValue) Proxy.newProxyInstance(
                    JSValue.class.getClassLoader(), new Class<?>[]{JSValue.class}, this);
        }

        @Override
        public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
            switch (method.getName()) {
                case "protect":
                    protects.incrementAndGet();
                    return null;
                case "unprotect":
                    unprotects.incrementAndGet();
                    return null;
                case "getIdentify":
                    return (long) System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                default:
                    return null;
            }
        }
    }

    @Test
    public void releaseAllUnprotectsEveryTrackedItemOnce() {
        HMListItemProtection protection = new HMListItemProtection();
        FakeValue first = new FakeValue();
        FakeValue second = new FakeValue();
        JSValue firstValue = first.create();
        JSValue secondValue = second.create();

        protection.track(firstValue);
        protection.track(secondValue);
        assertEquals(2, protection.size());

        // adapter.destroy() 调的就是这里。
        protection.releaseAll();

        // JSCallback.call 返回值自带强引用，adapter 不再额外 protect；释放时只 unprotect 一次。
        assertEquals(0, first.protects.get());
        assertEquals(1, first.unprotects.get());
        assertEquals(0, second.protects.get());
        assertEquals(1, second.unprotects.get());
        assertEquals(0, protection.size());
    }

    @Test
    public void repeatedTrackIsReleasedAsManyTimesAsTracked() {
        HMListItemProtection protection = new HMListItemProtection();
        FakeValue fake = new FakeValue();
        JSValue value = fake.create();

        protection.track(value);
        protection.track(value);
        assertEquals(2, protection.size());

        assertTrue(protection.release(value));
        assertEquals(1, fake.unprotects.get());
        assertEquals(1, protection.size());

        assertTrue(protection.release(value));
        assertEquals(2, fake.unprotects.get());
        assertEquals(0, protection.size());

        // 已经释放过的条目不再重复 unprotect，避免把引用计数减成负数。
        assertFalse(protection.release(value));
        assertEquals(2, fake.unprotects.get());
    }
}
