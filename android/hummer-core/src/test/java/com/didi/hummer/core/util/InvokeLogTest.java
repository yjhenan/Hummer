package com.didi.hummer.core.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * 原生调用调试日志只带类名、方法名、objectID 与参数个数。
 *
 * 这些方法不接受参数值，测试锁定格式：以后若有人把值拼回日志，必须先改签名，用例会先失败。
 */
public class InvokeLogTest {

    @Test
    public void javaInvokedOnlyCarriesNameAndParamCount() {
        String msg = InvokeLog.javaInvoked(7L, "Input", "setText", 2);

        assertEquals("[Java invoked][objectID=7][className=Input][method=setText][params=2]", msg);
        assertFalse(msg.contains("FAKE123"));
    }

    @Test
    public void callFunctionOnlyCarriesParamCount() {
        assertEquals("NAPIValue.callFunction, onUpdate: params=3", InvokeLog.callFunction("onUpdate", 3));
    }

    @Test
    public void jsFunctionCallOnlyCarriesParamCount() {
        assertEquals("onJsFunctionCall: <save> params=1", InvokeLog.jsFunctionCall("save", 1));
    }

    @Test
    public void eventOnlyCarriesParamCount() {
        assertEquals("event: page_open, params=4", InvokeLog.event("page_open", 4));
    }
}
