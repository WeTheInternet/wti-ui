package net.wti.ui.modelbind;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.ui.VerticalGroup;
import com.badlogic.gdx.utils.Disposable;
import xapi.fu.Do;
import xapi.model.api.Model;
import xapi.model.api.ModelList;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/// Binds a ModelList and its immediate members to a vertical group on the render thread.
/// All binding calls and mutations of the bound list and its members must run on that thread.
/// Post background results to the render thread before applying them to any observed model.
/// Observers mark changes for the next act, so Scene2D never mutates during XApi notification.
/// Each stable ID owns one actor across moves and model replacements. Row code owns any
/// local draft, Apply and Cancel actions. Dispose when the host closes.
public final class ModelListBinding<M extends Model, R extends Actor> implements Disposable {
    private final Function<M, String> identity;
    private final Function<String, R> create;
    private final BiConsumer<R, M> update;
    private final Consumer<R> release;
    private final Map<String, Row> rows = new LinkedHashMap<>();
    private Iterable<M> source;
    private Do unsubscribe = Do.NOTHING;
    private boolean changed;
    private boolean disposed;

    private final VerticalGroup group = new VerticalGroup() {
        @Override
        public void act(final float delta) {
            if (changed) {
                reconcile(snapshot(source), false);
            }
            super.act(delta);
        }
    };

    /// IDs must be unique and stable across snapshots. Create a fresh actor for each new ID.
    /// Update receives the current model instance. Keep uncommitted input separate from
    /// displayed model values and avoid capturing an old instance in action listeners.
    public ModelListBinding(final Function<M, String> identity, final Function<String, R> create,
                            final BiConsumer<R, M> update) {
        this(identity, create, update, actor -> {});
    }

    /// Release receives each removed actor once, after detachment, including on unbind and disposal.
    /// Use it to dispose nested bindings. Moves and same-ID replacements retain the actor.
    public ModelListBinding(final Function<M, String> identity, final Function<String, R> create,
                            final BiConsumer<R, M> update, final Consumer<R> release) {
        this.identity = identity;
        this.create = create;
        this.update = update;
        this.release = release;
        group.grow().top();
    }

    /// Add this group to the stage or a scroll pane. The binding owns its children.
    public VerticalGroup getView() {
        return group;
    }

    /// Replace the observed list, or pass null to unbind and remove all rows.
    public void setList(final ModelList<M> list) {
        bind(list, list);
    }

    /// Editor-owned order. The caller resubmits on structural changes. Member
    /// observation and actor lifetime are identical to a live ModelList binding.
    void setDraftOrder(final List<M> order) {
        bind(order, null);
    }

    private void bind(final Iterable<M> list, final ModelList<M> observed) {
        if (disposed) {
            throw new IllegalStateException("Binding is disposed");
        }
        final Map<String, M> snapshot = snapshot(list);
        if (source != list) {
            unsubscribe.done();
            source = list;
            unsubscribe = observed == null ? Do.NOTHING : observed.onGlobalChange((name, before, after) -> changed = true);
        }
        reconcile(snapshot, false);
    }

    /// Resnapshot immediately after changes without an event, including direct map
    /// reordering and JRE proxy clear(). Normal add/remove and member setters are observed.
    public void refresh() {
        reconcile(snapshot(source), true);
    }

    private Map<String, M> snapshot(final Iterable<M> list) {
        final Map<String, M> snapshot = new LinkedHashMap<>();
        if (list != null && (!(list instanceof ModelList) || ((ModelList<?>) list).getModels() != null)) {
            for (final M model : list) {
                final String id = identity.apply(model);
                if (id == null || id.isEmpty() || snapshot.put(id, model) != null) {
                    throw new IllegalArgumentException("Expected distinct non-empty row IDs");
                }
            }
        }
        return snapshot;
    }

    private void reconcile(final Map<String, M> snapshot, final boolean force) {
        changed = false;
        final Iterator<Map.Entry<String, Row>> remaining = rows.entrySet().iterator();
        while (remaining.hasNext()) {
            final Map.Entry<String, Row> entry = remaining.next();
            if (!snapshot.containsKey(entry.getKey())) {
                final Row removed = entry.getValue();
                remaining.remove();
                removed.detach();
            }
        }
        int index = 0;
        for (final Map.Entry<String, M> entry : snapshot.entrySet()) {
            final Row row = rows.computeIfAbsent(entry.getKey(), Row::new);
            row.bind(entry.getValue(), force);
            // Reorder in place. Detaching a surviving actor would drop its keyboard focus.
            if (group.getChildren().get(index) != row.actor) {
                group.swapActor(index, row.actor.getZIndex());
                group.invalidateHierarchy();
            }
            index++;
        }
    }

    @Override
    public void dispose() {
        if (!disposed) {
            setList(null);
            disposed = true;
        }
    }

    private final class Row {
        private final R actor;
        private M member;
        private Do detachMember = Do.NOTHING;
        private boolean dirty;

        private Row(final String id) {
            actor = create.apply(id);
            group.addActor(actor);
        }

        private void bind(final M model, final boolean force) {
            if (member != model) {
                detachMember.done();
                member = model;
                detachMember = member.onGlobalChange((name, before, after) -> {
                    dirty = true;
                    changed = true;
                });
                dirty = true;
            }
            if (dirty || force) {
                dirty = false;
                update.accept(actor, member);
            }
        }

        private void detach() {
            detachMember.done();
            actor.remove();
            release.accept(actor);
        }
    }
}
