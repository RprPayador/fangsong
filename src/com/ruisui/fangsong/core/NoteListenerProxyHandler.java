package com.ruisui.fangsong.core;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;

/**
 * 笔记对象事件监听器的纯 Java 动态代理处理器。
 *
 * <p>显式处理 {@link Object} 基础方法（{@code equals}、{@code hashCode}、{@code toString}），
 * 并为所有基本类型返回值提供非空默认值，避免宿主管理监听器或回调异常时因拆箱 {@code null}
 * 抛出未捕获的 {@link NullPointerException}。
 */
public final class NoteListenerProxyHandler implements InvocationHandler {

    /** 事件分发与错误日志回调接口。 */
    public interface Callbacks {
        void onObjectAdded(Object[] args);

        void onObjectRemoved(Object[] args);

        void onError(Throwable t);
    }

    private final Callbacks callbacks;

    public NoteListenerProxyHandler(Callbacks callbacks) {
        this.callbacks = callbacks;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) {
        if (method == null) {
            return null;
        }
        Class<?> returnType = method.getReturnType();
        try {
            if (method.getDeclaringClass() == Object.class) {
                return handleObjectMethod(proxy, method, args, returnType);
            }
            String name = method.getName();
            if (callbacks != null) {
                if ("onObjectAdded".equals(name)) {
                    callbacks.onObjectAdded(args);
                } else if ("onObjectRemoved".equals(name)) {
                    callbacks.onObjectRemoved(args);
                }
            }
            return defaultReturnValue(returnType);
        } catch (Throwable t) {
            reportError(t);
            return defaultReturnValue(returnType);
        }
    }

    private static Object handleObjectMethod(
            Object proxy, Method method, Object[] args, Class<?> returnType) {
        String name = method.getName();
        if ("equals".equals(name)) {
            return Boolean.valueOf(args != null && args.length == 1 && proxy == args[0]);
        }
        if ("hashCode".equals(name)) {
            return Integer.valueOf(System.identityHashCode(proxy));
        }
        if ("toString".equals(name)) {
            return "NoteListenerProxy@" + Integer.toHexString(System.identityHashCode(proxy));
        }
        return defaultReturnValue(returnType);
    }

    private void reportError(Throwable t) {
        if (callbacks == null) {
            return;
        }
        try {
            callbacks.onError(t);
        } catch (Throwable ignored) {
            // 错误日志回调自身抛出的异常必须在此截断，绝不向宿主进程透传。
        }
    }

    /**
     * 按方法返回类型返回安全默认值：8 种基本类型返回对应非空零值或 {@code false}，
     * {@code void}、引用类型与 {@code null} 返回 {@code null}。
     */
    public static Object defaultReturnValue(Class<?> returnType) {
        if (returnType == null || !returnType.isPrimitive() || returnType == void.class) {
            return null;
        }
        if (returnType == boolean.class) {
            return Boolean.FALSE;
        }
        if (returnType == byte.class) {
            return Byte.valueOf((byte) 0);
        }
        if (returnType == short.class) {
            return Short.valueOf((short) 0);
        }
        if (returnType == char.class) {
            return Character.valueOf('\0');
        }
        if (returnType == int.class) {
            return Integer.valueOf(0);
        }
        if (returnType == long.class) {
            return Long.valueOf(0L);
        }
        if (returnType == float.class) {
            return Float.valueOf(0f);
        }
        if (returnType == double.class) {
            return Double.valueOf(0d);
        }
        return null;
    }
}
