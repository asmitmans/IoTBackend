package io.github.asmitmans.iotbackend.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import io.github.asmitmans.iotbackend.exception.TooManyAttemptsException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Limits failed attempts per key (e.g. username) to mitigate brute-force attacks.
 * Reaching the failure threshold within the observation window triggers a temporary
 * lockout, and consecutive lockouts double in duration up to a maximum.
 */
public abstract class AttemptLimiter {

    private final int maxAttempts;

    private final Duration window;

    private final Duration baseLockout;

    private final Duration maxLockout;

    private final Duration resetAfter;

    private final String blockedMessage;

    private final Clock clock;

    private final Cache<String, AttemptState> attempts;

    protected AttemptLimiter(int maxAttempts, Duration window, Duration baseLockout, Duration maxLockout,
            Duration resetAfter, String blockedMessage, Clock clock) {
        this.maxAttempts = maxAttempts;
        this.window = window;
        this.baseLockout = baseLockout;
        this.maxLockout = maxLockout;
        this.resetAfter = resetAfter;
        this.blockedMessage = blockedMessage;
        this.clock = clock;
        this.attempts = Caffeine.newBuilder()
            .expireAfter(Expiry.writing((String key, AttemptState state) -> retention(state)))
            .maximumSize(10_000)
            .build();
    }

    /**
     * Verifies that the key is not locked out. Call it before each attempt; it does not
     * count as one.
     * @throws TooManyAttemptsException if the key is currently locked out
     */
    public void checkAllowed(String key) {
        AttemptState state = attempts.getIfPresent(normalize(key));
        if (state != null && state.isLockedAt(Instant.now(clock))) {
            throw new TooManyAttemptsException(blockedMessage);
        }
    }

    public void recordFailure(String key) {
        Instant now = Instant.now(clock);
        attempts.asMap().compute(normalize(key), (k, state) -> nextState(state, now));
    }

    public void recordSuccess(String key) {
        attempts.invalidate(normalize(key));
    }

    /**
     * Returns the state after one more failure at the given instant. Failures during a
     * lockout do not extend it. The lockout count carries over between lockouts until
     * resetAfter has elapsed since the last one ended.
     */
    private AttemptState nextState(AttemptState state, Instant now) {
        if (state == null) {
            return AttemptState.firstFailureAt(now);
        }
        if (state.isLockedAt(now)) {
            return state;
        }

        int lockoutCount = state.lockoutCount();
        Instant lockedUntil = state.lockedUntil();
        if (lockedUntil != null && !now.isBefore(lockedUntil.plus(resetAfter))) {
            lockoutCount = 0;
            lockedUntil = null;
        }

        boolean windowOpen = state.windowStart() != null && now.isBefore(state.windowStart().plus(window));
        int failures = windowOpen ? state.failures() + 1 : 1;
        Instant windowStart = windowOpen ? state.windowStart() : now;

        if (failures >= maxAttempts) {
            int nextLockoutCount = lockoutCount + 1;
            return AttemptState.lockedOut(nextLockoutCount, now.plus(lockoutDuration(nextLockoutCount)));
        }
        return new AttemptState(failures, windowStart, lockoutCount, lockedUntil);
    }

    private Duration lockoutDuration(int lockoutCount) {
        Duration duration = baseLockout;
        for (int i = 1; i < lockoutCount && duration.compareTo(maxLockout) < 0; i++) {
            duration = duration.multipliedBy(2);
        }
        return duration.compareTo(maxLockout) > 0 ? maxLockout : duration;
    }

    private Duration retention(AttemptState state) {
        Instant relevantUntil = state.lockedUntil() != null ? state.lockedUntil().plus(resetAfter)
                : state.windowStart().plus(window);
        Duration remaining = Duration.between(Instant.now(clock), relevantUntil);
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    private String normalize(String key) {
        return key == null ? "" : key.trim().toLowerCase();
    }

    private record AttemptState(int failures, Instant windowStart, int lockoutCount, Instant lockedUntil) {

        static AttemptState firstFailureAt(Instant now) {
            return new AttemptState(1, now, 0, null);
        }

        static AttemptState lockedOut(int lockoutCount, Instant lockedUntil) {
            return new AttemptState(0, null, lockoutCount, lockedUntil);
        }

        boolean isLockedAt(Instant now) {
            return lockedUntil != null && now.isBefore(lockedUntil);
        }
    }

}