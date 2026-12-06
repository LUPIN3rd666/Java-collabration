package com.trading.model;

/**
 * Trading-desk role of an agent, used by the GUI for permissions and labels.
 *
 * <p>This is deliberately separate from {@link AgentType}, which describes
 * <em>how</em> decisions are produced (a human or an automated strategy). The
 * role answers <em>what the operator is allowed to do</em>:</p>
 *
 * <ul>
 *   <li>{@link #MANUAL}: a human desk; the GUI may submit and cancel orders.</li>
 *   <li>{@link #STRATEGY}: an automated desk; the GUI may edit its strategy
 *       parameters but must not submit manual orders.</li>
 *   <li>{@link #LLM}: an LLM-driven desk; the strategy trades autonomously, the
 *       operator may not submit manual orders but may watch its logs and
 *       active orders.</li>
 * </ul>
 *
 * <p>When no explicit role is configured, {@link #defaultFor(AgentType)} keeps
 * the existing behaviour: {@code HUMAN -> MANUAL}, {@code AI -> STRATEGY}.</p>
 */
public enum TraderKind {

    /** Human manual desk: order entry and cancellation are allowed. */
    MANUAL,

    /** Automated strategy desk: strategy parameters may be configured. */
    STRATEGY,

    /** LLM-driven desk: autonomous trading, no manual order entry. */
    LLM;

    /**
     * @param type legacy participant type
     * @return the default role for that type, never {@code null}
     */
    public static TraderKind defaultFor(AgentType type) {
        return type == AgentType.HUMAN ? MANUAL : STRATEGY;
    }
}
