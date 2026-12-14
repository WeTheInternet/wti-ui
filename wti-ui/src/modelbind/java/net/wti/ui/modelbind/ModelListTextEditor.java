package net.wti.ui.modelbind;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Disposable;
import xapi.model.api.Model;
import xapi.model.api.ModelList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/// One parent's ordered single-line entries. Give each parent row its own editor and
/// dispose it in ModelListBinding's release callback. All calls run on the render thread.
/// Model keys must have stable, nonempty IDs unique within this parent.
/// Text and order stay local until Apply. Cancel reloads the latest source.
public final class ModelListTextEditor<M extends Model> extends Table implements Disposable {
    private final ModelListBinding<M, Table> rows;
    private final Supplier<M> create;
    private final Function<M, String> text;
    private final Function<Map<String, String>, String> submit;
    private final Label error;
    private final TextButton addButton;
    private final List<M> order = new ArrayList<>();
    private Map<String, String> baseline = Collections.emptyMap();
    private Map<String, String> sourceBeforeDeferredApply;
    private ModelList<M> source;
    private boolean disposed;
    private boolean submitting;
    private boolean reboundDuringSubmit;
    private boolean cancelAfterSubmit;

    /// Create supplies a fresh keyed member for Add. Submit receives an immutable,
    /// ordered ID-to-text snapshot. Only null accepts the draft. Every non-null
    /// result rejects it. A changed source or a call to setList during
    /// submission supplies the authoritative result. Call setList explicitly
    /// when normalization restores the previous value or replaces the container.
    /// Otherwise reflection is deferred. Unchanged refreshes preserve the draft and
    /// further edits cannot be submitted until the source catches up or Cancel
    /// reloads it. The host owns persistence.
    public ModelListTextEditor(final Skin skin, final Function<M, String> text, final Supplier<M> create,
                               final Function<Map<String, String>, String> submit) {
        super(skin);
        this.text = text;
        this.create = create;
        this.submit = submit;
        // Only reset and append populate the fields. A member notification must
        // never overwrite an in-progress draft.
        rows = new ModelListBinding<>(this::id, this::newRow, (row, member) -> {});
        add(rows.getView()).growX().row();
        error = new Label("", skin);
        error.setColor(Color.ORANGE);
        error.setWrap(true);
        add(error).growX().row();
        final Table actions = new Table(skin);
        addButton = button("Add", this::append);
        actions.add(addButton);
        actions.add(button("Apply", this::apply)).padLeft(6);
        actions.add(button("Cancel", this::cancel)).padLeft(6);
        add(actions).left();
        addCaptureListener(new InputListener() {
            @Override
            public boolean keyDown(final InputEvent event, final int key) {
                if (key != Keys.ESCAPE || disposed) {
                    return false;
                }
                cancel();
                event.stop();
                return true;
            }
        });
    }

    /// Bind or refresh the same parent's snapshot. A dirty draft survives replacement.
    /// Rebind on parent updates and call again to show external child edits when clean.
    public void setList(final ModelList<M> list) {
        if (disposed) {
            throw new IllegalStateException("Editor is disposed");
        }
        final Map<String, String> latest = snapshot(list);
        source = list;
        if (submitting) {
            reboundDuringSubmit = true;
            return;
        }
        // Parent refreshes may repeat the pre-submit source with new model instances.
        if (sourceBeforeDeferredApply != null && same(latest, sourceBeforeDeferredApply)) {
            return;
        }
        sourceBeforeDeferredApply = null;
        if (same(draft(), baseline)) {
            reset(latest);
        }
    }

    /// Discard pending edits, additions, removals and moves.
    /// During submission, reload the final source once the callback exits, including
    /// any normalization. Cancel controls the displayed draft and baseline while
    /// Apply still reports the callback's acceptance, rejection or exception.
    public void cancel() {
        if (submitting) {
            cancelAfterSubmit = true;
            return;
        }
        if (!disposed) {
            final boolean focused = getStage() != null && getStage().getKeyboardFocus() != null
                    && getStage().getKeyboardFocus().isDescendantOf(this);
            reset(snapshot(source));
            if (focused && getStage() != null && getStage().getKeyboardFocus() == null) {
                getStage().setKeyboardFocus(addButton);
            }
        }
    }

    /// Submit only changes. Reject stale drafts rather than overwriting a newer source.
    /// Recursive Apply returns false until the current submission completes.
    public boolean apply() {
        if (disposed || submitting) {
            return false;
        }
        final Map<String, String> current = draft();
        if (same(current, baseline)) {
            error.setText("");
            return true;
        }
        if (!same(snapshot(source), baseline)) {
            error.setText("List changed. Cancel to reload.");
            return false;
        }
        sourceBeforeDeferredApply = null;
        submitting = true;
        try {
            final String message = submit.apply(Collections.unmodifiableMap(current));
            if (cancelAfterSubmit) {
                return message == null;
            }
            if (message != null) {
                error.setText(message.isEmpty() ? "Changes rejected." : message);
                return false;
            }
            if (!disposed) {
                final Map<String, String> reflected = snapshot(source);
                if (reboundDuringSubmit || !same(reflected, baseline)) {
                    reset(reflected);
                } else {
                    sourceBeforeDeferredApply = baseline;
                    baseline = current;
                    error.setText("");
                }
            }
            return true;
        } finally {
            reboundDuringSubmit = false;
            submitting = false;
            if (cancelAfterSubmit) {
                cancelAfterSubmit = false;
                cancel();
            }
        }
    }

    private String id(final M member) {
        final String key = member.getKey() == null ? null : member.getKey().getId();
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("Expected a stable entry ID");
        }
        return key;
    }

    private String value(final M member) {
        final String value = text.apply(member);
        if (value != null && (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0)) {
            throw new IllegalArgumentException("Expected a single-line entry");
        }
        return value == null ? "" : value;
    }

    private Map<String, String> snapshot(final ModelList<M> list) {
        final Map<String, String> result = new LinkedHashMap<>();
        if (list != null && list.getModels() != null) {
            for (final M member : list) {
                if (result.put(id(member), value(member)) != null) {
                    throw new IllegalArgumentException("Duplicate entry ID");
                }
            }
        }
        return result;
    }

    private Map<String, String> draft() {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final Actor row : rows.getView().getChildren()) {
            result.put(row.getName(), input(row).getText());
        }
        return result;
    }

    private static boolean same(final Map<String, String> a, final Map<String, String> b) {
        return a.equals(b) && new ArrayList<>(a.keySet()).equals(new ArrayList<>(b.keySet()));
    }

    private void reset(final Map<String, String> latest) {
        order.clear();
        if (source != null && source.getModels() != null) {
            for (final M member : source) {
                order.add(member);
            }
        }
        rebuild();
        for (final Actor row : rows.getView().getChildren()) {
            input(row).setText(latest.get(row.getName()));
        }
        sourceBeforeDeferredApply = null;
        baseline = latest;
        error.setText("");
    }

    private void rebuild() {
        rows.setDraftOrder(order);
        error.setText("");
    }

    private void append() {
        final M member = create.get();
        final String key = id(member);
        if (draft().containsKey(key) || baseline.containsKey(key)) {
            error.setText("Choose a new entry ID.");
            return;
        }
        final String initial = value(member);
        order.add(member);
        rebuild();
        input(rows.getView().getChildren().peek()).setText(initial);
        focus(order.size() - 1);
    }

    private void focus(final int index) {
        if (getStage() != null) {
            getStage().setKeyboardFocus(order.isEmpty() ? addButton : input(rows.getView().getChildren().get(index)));
        }
    }

    private void move(final Table row, final int offset) {
        final int index = row.getZIndex();
        final int next = index + offset;
        if (index >= 0 && next >= 0 && next < order.size()) {
            Collections.swap(order, index, next);
            rebuild();
        }
    }

    private void removeRow(final Table row) {
        final int index = row.getZIndex();
        if (index >= 0) {
            order.remove(index);
            rebuild();
            focus(Math.min(index, order.size() - 1));
        }
    }

    private static TextField input(final Actor row) {
        return (TextField) ((Table) row).getChildren().first();
    }

    private Table newRow(final String key) {
        final Table row = new Table(getSkin());
        row.setName(key);
        final TextField field = new TextField("", getSkin());
        // A skin without the glyph must not silently erase a stored character.
        field.setOnlyFontChars(false);
        field.addListener(new ChangeListener() {
            @Override
            public void changed(final ChangeEvent event, final Actor actor) {
                error.setText("");
            }
        });
        row.add(field).minWidth(0).growX();
        row.add(button("Up", () -> move(row, -1)));
        row.add(button("Down", () -> move(row, 1)));
        row.add(button("Remove", () -> removeRow(row)));
        field.addCaptureListener(new InputListener() {
            @Override
            public boolean keyDown(final InputEvent event, final int key) {
                if (key != Keys.UP && key != Keys.DOWN) {
                    return false;
                }
                move(row, key == Keys.UP ? -1 : 1);
                event.stop();
                return true;
            }
        });
        return row;
    }

    private TextButton button(final String caption, final Runnable action) {
        final TextButton button = new TextButton(caption, getSkin());
        button.addListener(new ChangeListener() {
            @Override
            public void changed(final ChangeEvent event, final Actor actor) {
                event.cancel();
                if (!disposed) {
                    action.run();
                }
            }
        });
        return button;
    }

    /// Detach nested list and member subscriptions, including pending draft rows.
    @Override
    public void dispose() {
        if (!disposed) {
            disposed = true;
            rows.dispose();
            order.clear();
            source = null;
            sourceBeforeDeferredApply = null;
            baseline = Collections.emptyMap();
        }
    }
}
