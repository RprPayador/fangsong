package com.ruisui.fangsong.core;

/**
 * 纯 Java 宿主进程范围判定、入口初始化幂等守卫与控制接收器重试状态机。
 *
 * <p>集中约束以下三条生命周期不变量：
 * <ul>
 *   <li>仅当包名与进程名均精确等于 {@link ControlProtocol#NOTES_PACKAGE} 时允许模块附着，
 *       拒绝三星笔记后台子进程（例如带冒号后缀的进程）、空值及其他包名。</li>
 *   <li>同一主进程内重复触发 {@code handleLoadPackage} 时，已完成的反射桥接初始化与
 *       白名单钩子挂载保持幂等，不重复安装钩子或破坏已就绪的反射句柄。</li>
 *   <li>只要控制接收器尚未注册（{@code receiverRegistered == false}）且未达到重试上限，
 *       即持续以单并发去重节奏调度初始化重试；在延迟任务执行或调度异常时清除待执行标记，
 *       在接收器注册成功后清零重试计数。</li>
 * </ul>
 */
public final class HostLifecyclePolicy {
    public static final int DEFAULT_RETRY_LIMIT = 40;

    /** 初始化重试调度决策。 */
    public enum RetryDecision {
        /** 控制接收器已注册，无需重试并已清零计数。 */
        ALREADY_REGISTERED,
        /** 已有在途延迟重试任务，本次调用去重跳过。 */
        ALREADY_PENDING,
        /** 已达到最大重试次数，保持 fail-closed 停止调度。 */
        LIMIT_REACHED,
        /** 允许入队一次新的延迟重试任务（已置位待执行标记并递增计数）。 */
        SCHEDULE
    }

    private final int retryLimit;
    private boolean bridgeInitialized = false;
    private boolean hooksInstalled = false;
    private int retryCount = 0;
    private boolean retryPending = false;

    public HostLifecyclePolicy() {
        this(DEFAULT_RETRY_LIMIT);
    }

    public HostLifecyclePolicy(int retryLimit) {
        if (retryLimit <= 0) {
            throw new IllegalArgumentException("重试上限必须为正整数: " + retryLimit);
        }
        this.retryLimit = retryLimit;
    }

    /**
     * 判定当前加载目标是否为三星笔记主进程。
     * 仅当 {@code packageName} 与 {@code processName} 均精确等于
     * {@link ControlProtocol#NOTES_PACKAGE} 时返回 {@code true}。
     */
    public static boolean isHostMainProcess(String packageName, String processName) {
        return ControlProtocol.NOTES_PACKAGE.equals(packageName)
                && ControlProtocol.NOTES_PACKAGE.equals(processName);
    }

    /** 返回当前是否需要执行反射桥接初始化。 */
    public synchronized boolean shouldInitBridge() {
        return !bridgeInitialized;
    }

    /** 标记反射桥接已成功初始化。 */
    public synchronized void markBridgeInitialized() {
        bridgeInitialized = true;
    }

    /** 返回反射桥接是否已完成初始化。 */
    public synchronized boolean isBridgeInitialized() {
        return bridgeInitialized;
    }

    /** 返回当前是否需要安装白名单钩子（要求桥接已就绪且钩子尚未安装）。 */
    public synchronized boolean shouldInstallHooks() {
        return bridgeInitialized && !hooksInstalled;
    }

    /** 标记白名单钩子已成功安装。 */
    public synchronized void markHooksInstalled() {
        hooksInstalled = true;
    }

    /** 返回白名单钩子是否已完成安装。 */
    public synchronized boolean isHooksInstalled() {
        return hooksInstalled;
    }

    /**
     * 请求一次控制接收器初始化重试。
     *
     * @param receiverRegistered 当前控制广播接收器是否已成功注册
     * @return 本次请求的调度决策
     */
    public synchronized RetryDecision requestInitRetry(boolean receiverRegistered) {
        if (receiverRegistered) {
            retryCount = 0;
            retryPending = false;
            return RetryDecision.ALREADY_REGISTERED;
        }
        if (retryPending) {
            return RetryDecision.ALREADY_PENDING;
        }
        if (retryCount >= retryLimit) {
            return RetryDecision.LIMIT_REACHED;
        }
        retryPending = true;
        retryCount++;
        return RetryDecision.SCHEDULE;
    }

    /** 延迟重试任务开始实际执行时调用，清除在途待执行标记。 */
    public synchronized void onInitRetryRun() {
        retryPending = false;
    }

    /** 延迟重试任务调度抛异常或入队失败时调用，回滚在途待执行标记。 */
    public synchronized void onInitRetryScheduleFailed() {
        retryPending = false;
    }

    /** 控制接收器成功注册后调用，清零重试计数并清除待执行标记。 */
    public synchronized void onReceiverRegistered() {
        retryCount = 0;
        retryPending = false;
    }

    public int retryLimit() {
        return retryLimit;
    }

    public synchronized int retryCount() {
        return retryCount;
    }

    public synchronized boolean isRetryPending() {
        return retryPending;
    }
}
