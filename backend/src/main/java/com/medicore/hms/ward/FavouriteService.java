package com.medicore.hms.ward;

import com.medicore.hms.audit.AuditService;
import com.medicore.hms.common.BadRequestException;
import com.medicore.hms.common.ConflictException;
import com.medicore.hms.common.Db;
import com.medicore.hms.common.NotFoundException;
import com.medicore.hms.identity.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A doctor's prescription favourites: a name, the diagnosis words it is for, medicines in the consultation's own
 * format (dose, frequency like 1-0-1, duration, instructions), advice and lab tests. Private unless shared with the
 * hospital's doctors; only the owner changes or removes one. Another doctor can copy a shared one to make it theirs.
 */
@Service
public class FavouriteService {

    public record ItemRequest(UUID medicineId, @NotBlank(message = "Write the medicine") @Size(max = 200) String medicineName,
                              @Size(max = 50) String dose, @Size(max = 50) String frequency, @Size(max = 50) String duration,
                              @Size(max = 200) String instructions) {
    }

    public record FavouriteRequest(@NotBlank(message = "Give the favourite a name") @Size(max = 100) String name,
                                   @Size(max = 300) String diagnosis, @Size(max = 2000) String advice, boolean shared,
                                   @Size(max = 30, message = "Up to 30 medicines") List<@NotNull @Valid ItemRequest> items,
                                   @Size(max = 20, message = "Up to 20 lab tests") List<@NotNull UUID> labTestIds) {
    }

    public record SuggestRequest(@Size(max = 1000) String diagnosis) {
    }

    public record ItemView(UUID medicineId, String medicineName, String dose, String frequency, String duration, String instructions) {
    }

    public record TestView(UUID id, String code, String name) {
    }

    public record FavouriteView(UUID id, String name, String diagnosis, String advice, boolean shared, boolean mine,
                                String ownerName, List<ItemView> items, List<TestView> labTests, int useCount, Instant updatedAt) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public FavouriteService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** The doctor's own favourites and the ones other doctors of this hospital have shared. */
    @Transactional(readOnly = true)
    public List<FavouriteView> list() {
        CurrentUser me = CurrentUser.get();
        return load(me, "f.archived_at IS NULL AND (f.owner_user_id = ? OR f.shared)", me.userId());
    }

    @Transactional(readOnly = true)
    public FavouriteView get(UUID id) {
        CurrentUser me = CurrentUser.get();
        return visible(me, id);
    }

    /** Favourites whose name or diagnosis words match the diagnosis typed, best first; at most six. */
    @Transactional(readOnly = true)
    public List<FavouriteView> suggest(SuggestRequest r) {
        CurrentUser me = CurrentUser.get();
        Set<String> typed = words(r.diagnosis());
        if (typed.isEmpty()) return List.of();
        record Scored(FavouriteView f, int score) {
        }
        List<Scored> scored = new ArrayList<>();
        for (FavouriteView f : list()) {
            Set<String> own = words(f.name() + " " + (f.diagnosis() == null ? "" : f.diagnosis()));
            int s = 0;
            for (String t : typed) {
                for (String o : own) {
                    if (o.equals(t) || (t.length() >= 4 && o.startsWith(t)) || (o.length() >= 4 && t.startsWith(o))) {
                        s++;
                        break;
                    }
                }
            }
            if (s > 0) scored.add(new Scored(f, s));
        }
        scored.sort(Comparator.comparingInt((Scored x) -> -x.score()).thenComparing(x -> !x.f().mine())
                .thenComparingInt(x -> -x.f().useCount()).thenComparing(x -> x.f().name()));
        return scored.stream().limit(6).map(Scored::f).toList();
    }

    @Transactional
    public FavouriteView create(FavouriteRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        Checked c = check(h, r);
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        uniqueName(h, me.userId(), r.name().trim(), null);
        jdbc.update("""
                INSERT INTO rx_favourites (id, hospital_id, owner_user_id, name, diagnosis, advice, shared, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, h, me.userId(), r.name().trim(), WardSupport.blankToNull(r.diagnosis()), WardSupport.blankToNull(r.advice()),
                r.shared(), Db.ts(now), Db.ts(now));
        children(h, id, c);
        audit.record(h, me.userId(), "RX_FAVOURITE_SAVED", "RX_FAVOURITE", id, r.name().trim() + (r.shared() ? " (shared)" : ""));
        return visible(me, id);
    }

    @Transactional
    public FavouriteView update(UUID id, FavouriteRequest r) {
        CurrentUser me = CurrentUser.get();
        UUID h = me.hospitalId();
        owned(me, id);
        Checked c = check(h, r);
        uniqueName(h, me.userId(), r.name().trim(), id);
        jdbc.update("""
                UPDATE rx_favourites SET name = ?, diagnosis = ?, advice = ?, shared = ?, updated_at = ? WHERE id = ? AND hospital_id = ?
                """, r.name().trim(), WardSupport.blankToNull(r.diagnosis()), WardSupport.blankToNull(r.advice()), r.shared(),
                Db.ts(Instant.now()), id, h);
        jdbc.update("DELETE FROM rx_favourite_items WHERE favourite_id = ? AND hospital_id = ?", id, h);
        jdbc.update("DELETE FROM rx_favourite_tests WHERE favourite_id = ? AND hospital_id = ?", id, h);
        children(h, id, c);
        audit.record(h, me.userId(), "RX_FAVOURITE_SAVED", "RX_FAVOURITE", id, r.name().trim() + (r.shared() ? " (shared)" : ""));
        return visible(me, id);
    }

    /** Removes it from the lists. The owner only. */
    @Transactional
    public void remove(UUID id) {
        CurrentUser me = CurrentUser.get();
        owned(me, id);
        jdbc.update("UPDATE rx_favourites SET archived_at = ? WHERE id = ? AND hospital_id = ?", Db.ts(Instant.now()), id, me.hospitalId());
        audit.record(me.hospitalId(), me.userId(), "RX_FAVOURITE_REMOVED", "RX_FAVOURITE", id, null);
    }

    /** Makes a private copy of a favourite this doctor can see (usually one shared by a colleague). */
    @Transactional
    public FavouriteView copy(UUID id) {
        CurrentUser me = CurrentUser.get();
        FavouriteView f = visible(me, id);
        String name = f.name();
        for (int i = 2; nameTaken(me.hospitalId(), me.userId(), name, null); i++) {
            name = (f.name().length() > 90 ? f.name().substring(0, 90) : f.name()) + " (" + i + ")";
        }
        return create(new FavouriteRequest(name, f.diagnosis(), f.advice(), false,
                f.items().stream().map(x -> new ItemRequest(x.medicineId(), x.medicineName(), x.dose(), x.frequency(), x.duration(),
                        x.instructions())).toList(), f.labTests().stream().map(TestView::id).toList()));
    }

    /** Counts a use, so the doctor's most used favourites come first in the suggestions. */
    @Transactional
    public void used(UUID id) {
        CurrentUser me = CurrentUser.get();
        visible(me, id);
        jdbc.update("UPDATE rx_favourites SET use_count = use_count + 1, last_used_at = ? WHERE id = ? AND hospital_id = ?",
                Db.ts(Instant.now()), id, me.hospitalId());
    }

    // ------------------------------------------------------------------ helpers

    private record Checked(List<ItemRequest> items, List<UUID> tests, Map<UUID, String> medicineNames) {
    }

    private Checked check(UUID h, FavouriteRequest r) {
        List<ItemRequest> items = r.items() == null ? List.of() : r.items();
        List<UUID> tests = r.labTestIds() == null ? List.of() : new ArrayList<>(new LinkedHashSet<>(r.labTestIds()));
        if (items.isEmpty() && tests.isEmpty() && WardSupport.blankToNull(r.advice()) == null) {
            throw new BadRequestException("Add at least one medicine, a lab test or advice");
        }
        Map<UUID, String> names = new LinkedHashMap<>();
        for (ItemRequest i : items) {
            if (i.medicineId() == null || names.containsKey(i.medicineId())) continue;
            List<String> m = jdbc.queryForList("SELECT name FROM medicines WHERE id = ? AND hospital_id = ?", String.class, i.medicineId(), h);
            if (m.isEmpty()) throw new BadRequestException("Medicine not found in this hospital's catalogue: " + i.medicineName());
            names.put(i.medicineId(), m.get(0));
        }
        for (UUID t : tests) {
            Integer n = jdbc.queryForObject("SELECT count(*) FROM lab_tests WHERE id = ? AND hospital_id = ? AND active", Integer.class, t, h);
            if (n == null || n == 0) throw new BadRequestException("Lab test not found in this hospital's list");
        }
        return new Checked(items, tests, names);
    }

    private void children(UUID h, UUID id, Checked c) {
        int order = 0;
        for (ItemRequest i : c.items()) {
            jdbc.update("""
                    INSERT INTO rx_favourite_items (id, hospital_id, favourite_id, medicine_id, medicine_name, dose, frequency, duration,
                        instructions, sort_order) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID(), h, id, i.medicineId(), i.medicineName().trim(), WardSupport.blankToNull(i.dose()),
                    WardSupport.blankToNull(i.frequency()), WardSupport.blankToNull(i.duration()), WardSupport.blankToNull(i.instructions()),
                    order++);
        }
        order = 0;
        for (UUID t : c.tests()) {
            jdbc.update("INSERT INTO rx_favourite_tests (hospital_id, favourite_id, lab_test_id, sort_order) VALUES (?, ?, ?, ?)", h, id, t, order++);
        }
    }

    private void uniqueName(UUID h, UUID owner, String name, UUID except) {
        if (nameTaken(h, owner, name, except)) throw new ConflictException("You already have a favourite called \"" + name + "\"");
    }

    private boolean nameTaken(UUID h, UUID owner, String name, UUID except) {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM rx_favourites WHERE hospital_id = ? AND owner_user_id = ? AND lower(name) = lower(?)
                  AND archived_at IS NULL AND id <> ?
                """, Integer.class, h, owner, name, except == null ? new UUID(0, 0) : except);
        return n != null && n > 0;
    }

    /** One the doctor may see: their own, or a colleague's shared one. Anything else is not found. */
    private FavouriteView visible(CurrentUser me, UUID id) {
        List<FavouriteView> rows = load(me, "f.id = ? AND f.archived_at IS NULL AND (f.owner_user_id = ? OR f.shared)", id, me.userId());
        if (rows.isEmpty()) throw new NotFoundException("Favourite not found");
        return rows.get(0);
    }

    private void owned(CurrentUser me, UUID id) {
        FavouriteView f = visible(me, id);
        if (!f.mine()) throw new AccessDeniedException("Only " + f.ownerName() + " can change this favourite. Copy it to make your own.");
    }

    private List<FavouriteView> load(CurrentUser me, String where, Object... args) {
        UUID h = me.hospitalId();
        List<Object> all = new ArrayList<>(List.of(args));
        all.add(h);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT f.*, u.full_name AS owner_name FROM rx_favourites f JOIN user_accounts u ON u.id = f.owner_user_id
                WHERE %s AND f.hospital_id = ? ORDER BY lower(f.name) LIMIT 500
                """.formatted(where), all.toArray());
        if (rows.isEmpty()) return List.of();
        Map<UUID, List<ItemView>> items = new LinkedHashMap<>();
        Map<UUID, List<TestView>> tests = new LinkedHashMap<>();
        List<UUID> ids = rows.stream().map(r -> (UUID) r.get("id")).toList();
        String in = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        List<Object> idArgs = new ArrayList<>(ids);
        idArgs.add(h);
        jdbc.query("SELECT * FROM rx_favourite_items WHERE favourite_id IN (" + in + ") AND hospital_id = ? ORDER BY sort_order", rs -> {
            items.computeIfAbsent(Db.uuid(rs, "favourite_id"), k -> new ArrayList<>()).add(new ItemView(Db.uuid(rs, "medicine_id"),
                    rs.getString("medicine_name"), rs.getString("dose"), rs.getString("frequency"), rs.getString("duration"),
                    rs.getString("instructions")));
        }, idArgs.toArray());
        jdbc.query("""
                SELECT t.favourite_id, l.id, l.code, l.name FROM rx_favourite_tests t JOIN lab_tests l ON l.id = t.lab_test_id
                WHERE t.favourite_id IN (%s) AND t.hospital_id = ? ORDER BY t.sort_order
                """.formatted(in), rs -> {
            tests.computeIfAbsent(Db.uuid(rs, "favourite_id"), k -> new ArrayList<>())
                    .add(new TestView(Db.uuid(rs, "id"), rs.getString("code"), rs.getString("name")));
        }, idArgs.toArray());
        List<FavouriteView> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            UUID id = (UUID) r.get("id");
            out.add(new FavouriteView(id, (String) r.get("name"), (String) r.get("diagnosis"), (String) r.get("advice"),
                    Boolean.TRUE.equals(r.get("shared")), me.userId().equals(r.get("owner_user_id")), (String) r.get("owner_name"),
                    items.getOrDefault(id, List.of()), tests.getOrDefault(id, List.of()), ((Number) r.get("use_count")).intValue(),
                    WardSupport.ts(r.get("updated_at"))));
        }
        return out;
    }

    private static final Set<String> STOP = Set.of("and", "with", "the", "for", "of", "in", "on", "to", "follow", "up", "review",
            "acute", "chronic", "mild", "known", "case", "c/o", "k/c/o");

    /** Lower-case words of two letters or more, without common filler words. */
    static Set<String> words(String text) {
        Set<String> out = new HashSet<>();
        if (text == null) return out;
        for (String w : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (w.length() >= 2 && !STOP.contains(w)) out.add(w);
        }
        return out;
    }
}
