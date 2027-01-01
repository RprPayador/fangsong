package com.ruisui.fangsong.core;

/**
 * 纯 Java 跨进程 OCR 连接状态机，不依赖任何 {@code android.*} 类型。
 *
 * <p>核心职责：
 * <ul>
 *   <li>显式维护 {@link State#IDLE}、{@link State#BINDING}、{@link State#CONNECTED}
 *       三种状态与单调递增的连接代数（generation）。</li>
 *   <li>通过单调时钟时间戳与 {@link OcrProtocol#BIND_TIMEOUT_MS} 检测挂起绑定超时，
 *       原子淘汰超时连接句柄并签发新一代连接令牌，避免客户端永久卡在绑定中状态。</li>
 *   <li>所有连接建立、断开、死亡监听与传输失败事件均按连接令牌、Binder 令牌与专属
 *       DeathRecipient 引用进行身份校验，彻底屏蔽旧连接延迟回调误拆新连接与误清缓存。</li>
 * </ul>
 */
public final class OcrConnectionState<C, B, D> {

    /** 连接生命周期状态。 */
    public enum State {
        IDLE,
        BINDING,
        CONNECTED
    }

    /** 发起绑定决策结果；锁外按此计划执行旧连接解绑与新连接绑定。 */
    public static final class BindPlan<C> {
        public final boolean shouldBind;
        public final long generation;
        public final C staleConnectionToUnbind;
        public final boolean timedOutPreviousBind;

        BindPlan(boolean shouldBind, long generation, C staleConnectionToUnbind) {
            this.shouldBind = shouldBind;
            this.generation = generation;
            this.staleConnectionToUnbind = staleConnectionToUnbind;
            this.timedOutPreviousBind = staleConnectionToUnbind != null;
        }
    }

    /** 拆连清理计划；仅当身份校验通过时返回，供适配层在锁外安全释放句柄。 */
    public static final class DropPlan<C, B, D> {
        public final long generation;
        public final C connection;
        public final B binder;
        public final D deathRecipient;
        public final boolean unlinkDeath;
        public final boolean unbind;
        public final boolean clearCache;
        public final String reason;

        DropPlan(long generation, C connection, B binder, D deathRecipient,
                 boolean unbind, boolean clearCache, String reason) {
            this.generation = generation;
            this.connection = connection;
            this.binder = binder;
            this.deathRecipient = deathRecipient;
            this.unlinkDeath = binder != null && deathRecipient != null;
            this.unbind = unbind && connection != null;
            this.clearCache = clearCache;
            this.reason = reason == null ? "" : reason;
        }
    }

    private final long bindTimeoutMs;
    private State state = State.IDLE;
    private long generation = 0L;
    private C activeConnection;
    private B activeBinder;
    private D activeDeathRecipient;
    private long bindStartedAtMs = -1L;
    private boolean closed = false;

    public OcrConnectionState() {
        this(OcrProtocol.BIND_TIMEOUT_MS);
    }

    public OcrConnectionState(long bindTimeoutMs) {
        if (bindTimeoutMs <= 0L) {
            throw new IllegalArgumentException("bindTimeoutMs 必须大于 0");
        }
        this.bindTimeoutMs = bindTimeoutMs;
    }

    public synchronized State state() {
        return state;
    }

    public synchronized long generation() {
        return generation;
    }

    public synchronized boolean isIdle() {
        return state == State.IDLE;
    }

    public synchronized boolean isBinding() {
        return !closed && state == State.BINDING;
    }

    public synchronized boolean isConnected() {
        return !closed && state == State.CONNECTED && activeBinder != null;
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    public synchronized C activeConnection() {
        return activeConnection;
    }

    public synchronized B activeBinder() {
        return activeBinder;
    }

    public synchronized D activeDeathRecipient() {
        return activeDeathRecipient;
    }

    public synchronized long bindStartedAtMs() {
        return bindStartedAtMs;
    }

    public long bindTimeoutMs() {
        return bindTimeoutMs;
    }

    /**
     * 快速判断是否需要发起新绑定（处于 IDLE，或 BINDING 已超过单调超时阈值）。
     * 用于热路径避免无效分配新的连接对象与 Intent。
     */
    public synchronized boolean shouldStartBind(long nowMs) {
        if (closed) {
            return false;
        }
        if (state == State.CONNECTED && activeBinder != null) {
            return false;
        }
        if (state == State.BINDING) {
            return isBindTimedOutLocked(nowMs);
        }
        return true;
    }

    /**
     * 原子决定本次绑定动作：复用活跃连接、等待未超时绑定，或淘汰超时旧连接并签发新代数。
     * 若状态机已进入终态关闭，则拒绝发起绑定。
     */
    public synchronized BindPlan<C> requestBind(C newConnection, long nowMs) {
        if (newConnection == null) {
            throw new IllegalArgumentException("newConnection 不能为空");
        }
        if (closed) {
            return new BindPlan<C>(false, generation, null);
        }
        if (state == State.CONNECTED && activeBinder != null) {
            return new BindPlan<C>(false, generation, null);
        }
        C stale = null;
        if (state == State.BINDING) {
            if (!isBindTimedOutLocked(nowMs)) {
                return new BindPlan<C>(false, generation, null);
            }
            stale = activeConnection;
        }
        generation++;
        state = State.BINDING;
        activeConnection = newConnection;
        activeBinder = null;
        activeDeathRecipient = null;
        bindStartedAtMs = nowMs;
        return new BindPlan<C>(true, generation, stale);
    }

    /**
     * 当 {@code bindService} 同步返回 {@code false} 或抛异常时回滚当前绑定态。
     * 仅当 {@code connection} 仍为当前活跃的 {@link State#BINDING} 令牌时生效。
     */
    public synchronized boolean onBindFailed(C connection) {
        if (connection == null || state != State.BINDING || activeConnection != connection) {
            return false;
        }
        resetToIdleLocked();
        return true;
    }

    /**
     * 将当前处于 {@link State#BINDING} 的连接推进至 {@link State#CONNECTED}。
     * 拒绝空 Binder、非当前活跃连接以及重复连接回调。
     */
    public synchronized boolean onConnected(C connection, B binder, D deathRecipient) {
        if (closed || connection == null || binder == null) {
            return false;
        }
        if (state != State.BINDING || activeConnection != connection) {
            return false;
        }
        state = State.CONNECTED;
        activeBinder = binder;
        activeDeathRecipient = deathRecipient;
        return true;
    }

    /**
     * 按连接令牌拆连，适用于 {@code onServiceDisconnected}、{@code onBindingDied}、
     * {@code onNullBinding} 及空 Binder 回调。
     */
    public synchronized DropPlan<C, B, D> dropByConnection(C expectedConnection, String reason) {
        if (expectedConnection == null || activeConnection != expectedConnection) {
            return null;
        }
        return dropActiveLocked(reason, true, true);
    }

    /**
     * 按活跃 Binder 令牌拆连，适用于后台传输异常（{@code DeadObjectException}/{@code RemoteException}）。
     */
    public synchronized DropPlan<C, B, D> dropByBinder(B expectedBinder, String reason) {
        if (expectedBinder == null || state != State.CONNECTED || activeBinder != expectedBinder) {
            return null;
        }
        return dropActiveLocked(reason, true, true);
    }

    /**
     * 按连接、Binder 与专属死亡监听三元组精确拆连，适用于 {@code binderDied()}
     * 及 {@code linkToDeath} 失败回滚。
     */
    public synchronized DropPlan<C, B, D> dropByDeath(
            C expectedConnection, B expectedBinder, D expectedDeathRecipient, String reason) {
        if (expectedConnection == null || activeConnection != expectedConnection) {
            return null;
        }
        if (expectedBinder == null || state != State.CONNECTED || activeBinder != expectedBinder) {
            return null;
        }
        if (expectedDeathRecipient != null && activeDeathRecipient != expectedDeathRecipient) {
            return null;
        }
        return dropActiveLocked(reason, true, true);
    }

    /**
     * 显式可复用解绑：清理当前活跃连接并回到 {@link State#IDLE}，保持未关闭状态以支持后续重连。
     */
    public synchronized DropPlan<C, B, D> unbind(String reason) {
        String effectiveReason = (reason == null || reason.isEmpty()) ? "unbind" : reason;
        if (activeConnection == null && activeBinder == null) {
            resetToIdleLocked();
            return null;
        }
        return dropActiveLocked(effectiveReason, true, true);
    }

    /**
     * 终态关闭：标记状态机已关闭并清理当前活跃连接；关闭后拒绝后续绑定与延迟到达的连接回调。
     */
    public synchronized DropPlan<C, B, D> close(String reason) {
        closed = true;
        String effectiveReason = (reason == null || reason.isEmpty()) ? "close" : reason;
        if (activeConnection == null && activeBinder == null) {
            resetToIdleLocked();
            return null;
        }
        return dropActiveLocked(effectiveReason, true, true);
    }

    private boolean isBindTimedOutLocked(long nowMs) {
        if (bindStartedAtMs < 0L) {
            return true;
        }
        return (nowMs - bindStartedAtMs) >= bindTimeoutMs;
    }

    private DropPlan<C, B, D> dropActiveLocked(String reason, boolean unbind, boolean clearCache) {
        DropPlan<C, B, D> plan = new DropPlan<C, B, D>(
                generation,
                activeConnection,
                activeBinder,
                activeDeathRecipient,
                unbind,
                clearCache,
                reason);
        resetToIdleLocked();
        return plan;
    }

    private void resetToIdleLocked() {
        state = State.IDLE;
        activeConnection = null;
        activeBinder = null;
        activeDeathRecipient = null;
        bindStartedAtMs = -1L;
    }
}
