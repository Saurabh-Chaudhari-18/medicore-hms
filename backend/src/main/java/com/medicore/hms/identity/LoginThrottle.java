package com.medicore.hms.identity;

import com.medicore.hms.common.ClientAddress;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stops password guessing. After a run of wrong passwords an account is locked for a while (even the right
 * password is refused), and one address can only make so many wrong attempts. Kept in memory and bounded;
 * a restart forgets it, which is acceptable for one server.
 */
@Component
public class LoginThrottle {

    static final long WINDOW_MS = 15 * 60 * 1000L;
    private static final int MAX_KEYS = 20_000;

    private final int perAccount;
    private final int perAddress;
    private final ClientAddress addresses;
    private final Map<String, long[]> failures = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, long[]> eldest) {
            return size() > MAX_KEYS;
        }
    };

    public LoginThrottle(@Value("${app.login.max-failures-per-account:10}") int perAccount,
                         @Value("${app.login.max-failures-per-address:50}") int perAddress,
                         ClientAddress addresses) {
        this.perAccount = perAccount;
        this.perAddress = perAddress;
        this.addresses = addresses;
    }

    /** True if this account or address has had too many wrong passwords recently. */
    public synchronized boolean blocked(String email, HttpServletRequest request) {
        long now = System.currentTimeMillis();
        return count("a|" + email.toLowerCase(), now) >= perAccount || count("ip|" + addresses.of(request), now) >= perAddress;
    }

    /** Records a wrong password and returns how many there have been for this account in the window. */
    public synchronized long failed(String email, HttpServletRequest request) {
        long now = System.currentTimeMillis();
        bump("ip|" + addresses.of(request), now);
        return bump("a|" + email.toLowerCase(), now);
    }

    public int perAccount() {
        return perAccount;
    }

    /** A right password, or the admin's reset, clears the account's count. */
    public synchronized void clear(String email) {
        failures.remove("a|" + email.toLowerCase());
    }

    private long count(String key, long now) {
        long[] f = failures.get(key);
        return f == null || f[1] < now - WINDOW_MS ? 0 : f[0];
    }

    private long bump(String key, long now) {
        long[] f = failures.get(key);
        if (f == null || f[1] < now - WINDOW_MS) {
            f = new long[]{0, now};
            failures.put(key, f);
        }
        f[0]++;
        f[1] = now;
        return f[0];
    }
}
