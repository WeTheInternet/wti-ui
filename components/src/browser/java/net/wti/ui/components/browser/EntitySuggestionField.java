package net.wti.ui.components.browser;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.List.ListStyle;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.FocusListener;

import java.util.function.Consumer;
import java.util.function.Function;

/// Single-choice autocomplete with a bounded page of inline suggestions.
/// The browser owns temporary navigation. Only a row click or Enter on a
/// highlight commits a key. Escape and focus loss discard the current query.
public final class EntitySuggestionField<E> extends Table {
    private final TextField input;
    private final Table rows = new Table();
    private final EntityBrowserModel<E> suggestions;
    private final Function<? super E, String> label;
    private final Consumer<? super E> onCommit;
    private final ListStyle style;
    private String committedKey;
    private boolean editing;
    private boolean restoring;

    /// Supply stable keys, query semantics and a single-line label for each entry.
    /// Set entries and interact with this field on the Scene2D render thread.
    public EntitySuggestionField(final Skin skin, final EntityBrowserKeyProvider<? super E> keys,
                                 final EntityBrowserMatcher<? super E> matcher, final int pageSize,
                                 final Function<? super E, String> label, final Consumer<? super E> onCommit) {
        super(skin);
        this.suggestions = new EntityBrowserModel<>(keys, matcher, pageSize);
        this.label = label;
        this.onCommit = onCommit;
        this.style = skin.get(ListStyle.class);
        input = new TextField("", skin) {
            @Override
            public void setDisabled(final boolean disabled) {
                super.setDisabled(disabled);
                // A host can lock and unlock without moving focus or releasing a pointer.
                if (disabled && editing) {
                    restore();
                }
            }
        };
        add(input).growX().row();
        add(rows).growX();
        input.addListener(new ChangeListener() {
            @Override
            public void changed(final ChangeEvent event, final Actor actor) {
                if (!restoring) {
                    beginQuery(input.getText());
                }
            }
        });
        input.addListener(new FocusListener() {
            @Override
            public void keyboardFocusChanged(final FocusEvent event, final Actor actor, final boolean focused) {
                if (!focused && editing) {
                    restore();
                }
            }
        });
        input.addCaptureListener(new InputListener() {
            @Override
            public boolean keyDown(final InputEvent event, final int key) {
                if (input.isDisabled() || !handleKey(key)) {
                    return false;
                }
                event.stop();
                return true;
            }
        });
    }

    /// Focus target for the host's traversal policy and placeholder text.
    /// Disabling this input cancels the query and any pending selection.
    public TextField getTextField() {
        return input;
    }

    /// Replace the snapshot, retaining only an exact stable-key match.
    public void setEntries(final Iterable<? extends E> entries) {
        suggestions.setEntries(entries);
        if (getSelectedEntity() == null) {
            committedKey = null;
        }
        if (editing) {
            // Browser fallback after deletion must never arm a different row for Enter.
            beginQuery(input.getText());
        } else {
            restore();
        }
    }

    /// Set the current value without emitting a user action. Null clears it.
    public void setSelectedKey(final String key) {
        if (key != null && suggestions.getEntry(key) == null) {
            throw new IllegalArgumentException("Unknown suggestion key");
        }
        committedKey = key;
        restore();
    }

    /// Returns the committed entry in the latest snapshot, or null.
    public E getSelectedEntity() {
        return suggestions.getEntry(committedKey);
    }

    private void beginQuery(final String query) {
        editing = true;
        suggestions.setQuery(query);
        suggestions.setPage(0);
        suggestions.clearSelection();
        showRows();
    }

    private boolean handleKey(final int key) {
        switch (key) {
            case Keys.UP:
            case Keys.DOWN:
                if (!editing) {
                    editing = true;
                    suggestions.setQuery("");
                    suggestions.setPage(0);
                    suggestions.setSelectedKey(committedKey);
                }
                suggestions.moveSelection(key == Keys.UP ? EntityBrowserDirection.UP : EntityBrowserDirection.DOWN, 1);
                showRows();
                return true;
            case Keys.ENTER:
            case Keys.NUMPAD_ENTER:
                if (editing && suggestions.getSelectedKey() != null) {
                    commit(suggestions.getSelectedKey());
                }
                return true;
            case Keys.ESCAPE:
                if (editing) {
                    restore();
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    private void showRows() {
        rows.clearChildren();
        for (final E entry : suggestions.getPageEntries()) {
            final String key = suggestions.keyOf(entry);
            final boolean highlighted = key.equals(suggestions.getSelectedKey());
            final Label.LabelStyle rowStyle = new Label.LabelStyle(style.font,
                    highlighted ? style.fontColorSelected : style.fontColorUnselected);
            if (highlighted) {
                rowStyle.background = style.selection;
            }
            final Label row = new Label(label.apply(entry), rowStyle);
            row.setEllipsis(true);
            row.addListener(new ClickListener() {
                @Override
                public void clicked(final InputEvent event, final float x, final float y) {
                    if (row.getParent() == rows && !input.isDisabled()) {
                        commit(key);
                    }
                }
            });
            rows.add(row).growX().row();
        }
    }

    private void commit(final String key) {
        committedKey = key;
        restore();
        onCommit.accept(getSelectedEntity());
    }

    private void restore() {
        editing = false;
        rows.clearChildren();
        final E selected = getSelectedEntity();
        restoring = true;
        try {
            input.setText(selected == null ? "" : label.apply(selected));
            input.selectAll();
        } finally {
            restoring = false;
        }
    }
}
