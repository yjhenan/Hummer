package com.didi.hummer.component.list;

import com.didi.hummer.core.engine.JSValue;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * List 条目 JSValue 的持有记账。
 *
 * 条目来自 `JSCallback.call`，`JSEngine.callFunction` 在 NAPI 侧用
 * `JsValueToJavaObject(..., isStrongRef=true)` 返回，**自带一个强引用**；
 * adapter 直接把这一个引用当作自己在 ViewHolder 生命周期内的持有，不再额外 protect。
 * 条目只要还在列表或 RecyclerView 回收池里等待复用就必须保持引用：
 * - 回收池超过上限时会直接丢掉 ViewHolder，没有任何回调，由自定义 RecycledViewPool 调
 *   {@link #release(JSValue)}；
 * - 整个 List 销毁时（JS 对象被回收或页面退出）由 adapter.destroy 调 {@link #releaseAll()}。
 *
 * 按 JSValue 对象身份记账：unprotect 必须作用在同一个 NAPI 引用上，不能按 objID
 * 重建一个包装对象去解保护。释放时只 unprotect 一次，正好抵掉返回值的强引用；
 * 若先 unprotect 再 protect 同一个引用，NAPI 会把它转成弱引用，再次 ref 时可能崩溃
 * （设备探针在 libqjs 的 napi_reference_ref 里复现过 SIGSEGV）。
 */
final class HMListItemProtection {

    private final Map<JSValue, Integer> entries = new IdentityHashMap<>();

    /** 记下 adapter 持有的条目引用；不额外增加引用计数。 */
    void track(JSValue value) {
        if (value == null) {
            return;
        }
        Integer count = entries.get(value);
        entries.put(value, count == null ? 1 : count + 1);
    }

    /**
     * 释放一次记账。没有记账或已经释放过时返回 false，避免重复 unprotect 破坏引用计数。
     */
    boolean release(JSValue value) {
        if (value == null) {
            return false;
        }
        Integer count = entries.get(value);
        if (count == null || count <= 0) {
            return false;
        }
        value.unprotect();
        if (count == 1) {
            entries.remove(value);
        } else {
            entries.put(value, count - 1);
        }
        return true;
    }

    void releaseAll() {
        for (Map.Entry<JSValue, Integer> entry : entries.entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) {
                entry.getKey().unprotect();
            }
        }
        entries.clear();
    }

    int size() {
        int total = 0;
        for (Integer count : entries.values()) {
            total += count;
        }
        return total;
    }
}
