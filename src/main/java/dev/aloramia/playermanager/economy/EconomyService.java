package dev.aloramia.playermanager.economy;

import dev.aloramia.playermanager.auth.SessionContext;
import dev.aloramia.playermanager.moderation.AuditService;
import dev.aloramia.playermanager.moderation.Permissions;
import dev.aloramia.playermanager.web.ApiException;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Panel-side economy actions on top of the optional Vault integration.
 *
 * <p>Validation, permissions and audit live here (the same contract as
 * {@code ActionService}): routes only translate JSON. Balances are rounded
 * to cents for display and audit; Vault itself keeps full precision. Vault
 * has no set-balance operation, so only give and take are offered.</p>
 */
public final class EconomyService {

    /** What the balance endpoint returns, available or not. */
    public record BalanceView(boolean available, String reason, Double balance, String currency, String backend) {

        static BalanceView unavailable(String reason) {
            return new BalanceView(false, reason, null, null, null);
        }
    }

    private final EconomyHook hook;
    private final AuditService audit;
    private final double maxAmount;

    public EconomyService(EconomyHook hook, AuditService audit, double maxAmount) {
        this.hook = hook;
        this.audit = audit;
        this.maxAmount = maxAmount;
    }

    /** Current balance for a player, online or offline. */
    public BalanceView balance(String rawUuid) {
        if (!hook.available()) {
            return BalanceView.unavailable(unavailableReason());
        }
        UUID uuid = parseUuid(rawUuid);
        Economy economy = hook.economy();
        double balance = economy.getBalance(Bukkit.getOfflinePlayer(uuid));
        return new BalanceView(true, null, round(balance),
                safeCurrencyName(economy), hook.backendName());
    }

    /**
     * Gives or takes money from a player and records it in the audit log.
     * Returns the new balance rounded to cents.
     */
    public Map<String, Object> act(SessionContext actor, String rawUuid, String rawOp, Double rawAmount) {
        if (!Permissions.can(actor.account(), Permissions.ACTION_ECONOMY)) {
            throw ApiException.forbidden("permission_denied", "Your account cannot do that.");
        }
        if (!hook.available()) {
            throw ApiException.conflict("economy_unavailable", unavailableReason());
        }
        String op = rawOp == null ? "" : rawOp.trim().toLowerCase(Locale.ROOT);
        if (!op.equals("give") && !op.equals("take")) {
            throw ApiException.badRequest("Choose give or take.");
        }
        if (rawAmount == null || !Double.isFinite(rawAmount) || rawAmount <= 0) {
            throw ApiException.badRequest("Enter an amount greater than zero.");
        }
        double amount = round(rawAmount);
        if (amount <= 0) {
            throw ApiException.badRequest("The amount is too small to be meaningful.");
        }
        if (amount > maxAmount) {
            throw ApiException.badRequest("Amounts above " + format(maxAmount) + " are not allowed from the panel.");
        }

        Economy economy = hook.economy();
        UUID uuid = parseUuid(rawUuid);
        OfflinePlayer target = Bukkit.getOfflinePlayer(uuid);
        double before = round(economy.getBalance(target));
        if (op.equals("take") && amount > before) {
            throw ApiException.badRequest("That is more than the player has (" + format(before) + ").");
        }

        EconomyResponse response = op.equals("give")
                ? economy.depositPlayer(target, amount)
                : economy.withdrawPlayer(target, amount);
        if (response == null || !response.transactionSuccess()) {
            String detail = response == null || response.errorMessage == null || response.errorMessage.isBlank()
                    ? "The economy provider rejected the transaction." : response.errorMessage;
            throw ApiException.conflict("economy_error", detail);
        }
        double after = round(economy.getBalance(target));

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("op", op);
        detail.put("amount", amount);
        detail.put("balanceBefore", before);
        detail.put("balanceAfter", after);
        detail.put("currency", safeCurrencyName(economy));
        detail.put("backend", hook.backendName());
        audit.record(actor.account().id(), staffName(actor), "action.economy." + op,
                uuid.toString(), target.getName(), detail);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("op", op);
        result.put("amount", amount);
        result.put("balance", after);
        result.put("currency", safeCurrencyName(economy));
        return result;
    }

    private String unavailableReason() {
        String reason = hook.unavailableReason();
        return reason == null || reason.isBlank() ? "The economy integration is not active." : reason;
    }

    private static String safeCurrencyName(Economy economy) {
        try {
            String name = economy.currencyNameSingular();
            return name == null || name.isBlank() ? null : name;
        } catch (Throwable failure) {
            return null;
        }
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw == null ? "" : raw.trim());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("That does not look like a player UUID.");
        }
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%,.2f", value);
    }

    private static String staffName(SessionContext actor) {
        String displayName = actor.account().displayName();
        return displayName == null || displayName.isBlank() ? actor.account().username() : displayName;
    }
}