package net.wti.ui.quest.impl;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Cell;
import com.badlogic.gdx.scenes.scene2d.ui.CheckBox;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.Disableable;
import net.wti.quest.api.ChecklistSnapshot;
import net.wti.quest.api.QuestStatus;
import net.wti.ui.controls.focus.KeyboardFocusScope;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** One acknowledged goal and its display branches. Save states update existing actors;
 * only changed membership, branch boundaries or explicit expansion changes rebuild the layout. */
final class ChecklistGoalView extends Table {
    private final Consumer<String> complete;
    private final ChecklistTreeView.Notes notes;
    private final Consumer<ChecklistNoteRow> claimMenu;
    private final Predicate<ChecklistNoteRow> claimNotes;
    private final Map<String, ChecklistNoteRow> actionRows = new LinkedHashMap<>();
    private final Map<String, CheckBox> boxes = new LinkedHashMap<>();
    private final Map<String, ChecklistSnapshot.Entry> entries = new LinkedHashMap<>();
    private final Map<String, Boolean> branches = new LinkedHashMap<>();
    private final Set<String> nestedTitles = new HashSet<>();
    private final Map<String, TextButton> branchHeaders = new LinkedHashMap<>();
    private final Label status;
    private final CheckBox.CheckBoxStyle normalStyle, waitingStyle;
    private ChecklistSnapshot snapshot;
    private List<String> shape;
    private List<String> orderedMembers;
    private TextButton toggle, retry;
    private Label count, placeholder;
    private Cell<?> retryCell;
    private boolean expanded = true, pending, loading, retryShown;
    private String error;
    private String requestedDefinition, requestedLive;
    private ChecklistNoteRow requestedRow;

    ChecklistGoalView(final Skin skin, final Consumer<String> complete) {
        this(skin, complete, null);
    }

    ChecklistGoalView(final Skin skin, final Consumer<String> complete, final ChecklistTreeView.Notes notes) {
        this(skin, complete, notes, null, null);
    }

    ChecklistGoalView(final Skin skin, final Consumer<String> complete, final ChecklistTreeView.Notes notes,
                      final Consumer<ChecklistNoteRow> claimMenu, final Predicate<ChecklistNoteRow> claimNotes) {
        super(skin);
        this.complete = complete;
        this.notes = notes;
        this.claimMenu = claimMenu;
        this.claimNotes = claimNotes;
        normalStyle = skin.get(CheckBox.CheckBoxStyle.class);
        waitingStyle = new CheckBox.CheckBoxStyle(normalStyle);
        // Disable interaction while preserving acknowledged content contrast, rather than dimming every task.
        waitingStyle.disabledFontColor = normalStyle.fontColor;
        waitingStyle.checkboxOnDisabled = normalStyle.checkboxOn;
        waitingStyle.checkboxOffDisabled = normalStyle.checkboxOff;
        status = new Label("", skin); status.setWrap(true);
        top().left();
    }

    void setSnapshot(final ChecklistSnapshot value) {
        snapshot = value;
        render();
        if (value == null || requestedRow == null) return;
        final ChecklistSnapshot.Entry acknowledged = entries.get(requestedDefinition);
        if (acknowledged != null && acknowledged.isComplete()
                && Objects.equals(acknowledged.getLiveKey(), requestedLive)) {
            final ChecklistNoteRow row = requestedRow;
            clearRequestedFold();
            // Only the row that requested the write may fold; a view replaced meanwhile is not its receipt.
            if (row.getParent() != null && actionRows.get(acknowledged.getDefinitionKey()) == row) {
                row.dismissForSwitch(); // Keep a note draft or write that began during completion.
            }
        }
    }

    private void clearRequestedFold() {
        requestedDefinition = null;
        requestedLive = null;
        requestedRow = null;
    }

    boolean isPending() { return pending; }

    void setPending(final boolean value) {
        pending = value;
        if (!value) clearRequestedFold();
        render();
    }
    void setLoading(final boolean value) { loading = value; render(); }
    void setError(final String value) { error = value; render(); }
    boolean isExpanded() { return expanded; }

    private void render() {
        final List<String> next = new ArrayList<>();
        final List<String> membership = new ArrayList<>();
        entries.clear();
        if (snapshot != null) {
            entries.put(snapshot.getRoot().getDefinitionKey(), snapshot.getRoot());
            for (final ChecklistSnapshot.Entry entry : snapshot.getChildren()) entries.put(entry.getDefinitionKey(), entry);
            addIdentity(next,snapshot.getRoot());
            addIdentity(membership,snapshot.getRoot());
            final List<ChecklistSnapshot.Entry> children=snapshot.getChildren();
            for (int start=0; start<children.size();) {
                final int end=branchEnd(children,start);
                // Track boundaries, not their labels. Renaming the whole group preserves its actors.
                next.add(Integer.toString(end-start));
                for (int i=start;i<end;i++) {
                    addIdentity(next,children.get(i));
                    addIdentity(membership,children.get(i));
                }
                start=end;
            }
        }
        if (!next.equals(shape)) {
            // A title edit can split/join presentation groups without changing their note addresses.
            // Keep the actual actors, not a copy of editor text or a reconstructed save attempt.
            final boolean regroup = shape != null && membership.equals(orderedMembers);
            shape = next;
            orderedMembers = membership;
            layoutPreservingFocus(regroup);
        }
        updateState();
    }

    private static void addIdentity(List<String> shape,ChecklistSnapshot.Entry entry) {
        shape.add(entry.getDefinitionKey());
        shape.add(entry.getMemberId());
    }

    private void layoutPreservingFocus(final boolean regroup) {
        final Stage stage = getStage();
        final Actor focused = stage == null ? null : stage.getKeyboardFocus();
        if (regroup && focused != null) {
            for (final ChecklistNoteRow row : actionRows.values()) {
                if (row.hasOpenNotePanel() && focused.isDescendantOf(row)) {
                    // Legacy rows can have multiple open editors with the same local control names.
                    // Regroup keeps this open row mounted; do not focus a similarly named sibling.
                    layoutRows(true);
                    if (getStage() == stage && focused.getStage() == stage && focused.isDescendantOf(row)
                            && row.isDescendantOf(this) && canRestoreFocus(focused)) {
                        stage.setKeyboardFocus(focused);
                    }
                    return;
                }
            }
        }
        KeyboardFocusScope.preserveFocus(this, () -> layoutRows(regroup));
    }

    private static boolean canRestoreFocus(final Actor actor) {
        if (actor instanceof Disableable && ((Disableable) actor).isDisabled()) return false;
        for (Actor parent = actor; parent != null; parent = parent.getParent()) {
            if (!parent.isVisible() || parent.getTouchable() == Touchable.disabled) return false;
        }
        return true;
    }

    private void layoutRows(final boolean regroup) {
        final Map<String, ChecklistNoteRow> retainedRows = regroup
                ? new LinkedHashMap<>(actionRows) : Collections.emptyMap();
        clearChildren(); boxes.clear(); nestedTitles.clear(); branchHeaders.clear(); actionRows.clear(); toggle = null; retry = null; count = null; placeholder = null;
        if (snapshot == null) {
            placeholder = new Label("", getSkin()); placeholder.setWrap(true);
            add(placeholder).growX().minWidth(0).minHeight(48).row();
        } else if (snapshot.getChildren().isEmpty()) {
            add(task(snapshot.getRoot(),false,retainedRows)).growX().minWidth(0).minHeight(48).row();
        } else {
            toggle = button("", "goal:" + snapshot.getRoot().getDefinitionKey(), () -> {
                if (expanded) {
                    for (final ChecklistNoteRow row : actionRows.values()) if (!row.mayLeave()) return;
                }
                expanded = !expanded; rebuild();
            });
            toggle.getLabel().setWrap(true);
            add(toggle).growX().minWidth(0).minHeight(48);
            count = new Label("", getSkin()); add(count).padLeft(12).row();
            if (expanded) add(members(retainedRows)).colspan(2).growX().minWidth(0).padLeft(12).row();
            retry = button("Finish goal", "finish:" + snapshot.getRoot().getDefinitionKey(), () -> {
                pending = true; updateState(); complete.accept(snapshot.getRoot().getLiveKey());
            });
            retry.setVisible(false); retryShown = false;
            retryCell = add(retry).colspan(2).height(0).minWidth(48).left(); row();
        }
        add(status).colspan(2).growX().minWidth(0).minHeight(24).padLeft(12).row();
    }

    private Table members(final Map<String, ChecklistNoteRow> retainedRows) {
        final Table body = new Table(getSkin());
        final List<ChecklistSnapshot.Entry> children = snapshot.getChildren();
        for (int i = 0; i < children.size();) {
            final ChecklistSnapshot.Entry first = children.get(i);
            final String prefix = prefix(first.getTitle());
            final int end=branchEnd(children,i);
            if (end == i + 1) {
                body.add(task(first,false,retainedRows)).growX().minWidth(0).minHeight(48).padTop(4).row();
            } else {
                // Contiguous legacy "Parent: item" labels become display branches in source order.
                // This neither edits definitions nor invents nested progress/assignment identities.
                final String branch = first.getDefinitionKey();
                // A previously collapsed display group must not hide an open editor newly grouped into it.
                if (!branches.getOrDefault(branch, true)) {
                    for (int j = i; j < end; j++) {
                        final ChecklistNoteRow retained = retainedRows.get(children.get(j).getDefinitionKey());
                        if (retained != null && retained.hasOpenNotePanel()) {
                            branches.put(branch, true);
                            break;
                        }
                    }
                }
                final boolean open = branches.getOrDefault(branch, true);
                final TextButton header = button((open ? "-  " : "+  ") + prefix, "branch:" + branch,
                        () -> {
                            for (final ChecklistNoteRow row : actionRows.values()) {
                                if (!row.mayLeave()) return;
                            }
                            branches.put(branch, !branches.getOrDefault(branch, true));
                            rebuild();
                        });
                branchHeaders.put(branch,header);
                header.getLabel().setWrap(true);
                body.add(header).growX().minWidth(0).minHeight(48).padTop(4).row();
                if (open) {
                    final Table nested = new Table(getSkin());
                    for (int j = i; j < end; j++) {
                        final ChecklistSnapshot.Entry entry = children.get(j);
                        nested.add(task(entry,true,retainedRows))
                                .growX().minWidth(0).minHeight(48).padTop(4).row();
                    }
                    body.add(nested).growX().minWidth(0).padLeft(20).row();
                }
            }
            i = end;
        }
        return body;
    }

    private static int branchEnd(final List<ChecklistSnapshot.Entry> children, int start) {
        final String label=prefix(children.get(start).getTitle());
        int end=start+1;
        if (!label.isEmpty()) {
            while (end<children.size() && label.equals(prefix(children.get(end).getTitle()))) end++;
        }
        return end;
    }

    private static String prefix(final String title) {
        if (title == null) return "";
        final int colon = title.indexOf(": ");
        return colon > 0 && colon + 2 < title.length() ? title.substring(0, colon).trim() : "";
    }

    private void rebuild() { shape = null; render(); }

    private Actor task(final ChecklistSnapshot.Entry entry, final boolean nested,
                       final Map<String, ChecklistNoteRow> retainedRows) {
        final String key = entry.getDefinitionKey();
        if (nested) nestedTitles.add(key);
        final ChecklistNoteRow retained = retainedRows.get(key);
        if (retained != null) {
            boxes.put(key, retained.completionCheckbox());
            actionRows.put(key, retained);
            return retained;
        }
        final CheckBox checkbox = check(entry);
        if (claimMenu != null) {
            final ChecklistNoteRow actions = new ChecklistNoteRow(getSkin(), checkbox,
                    snapshot.getRoot().getDefinitionKey(), entry.getMemberId(), notes, null, claimMenu, claimNotes);
            actionRows.put(entry.getDefinitionKey(), actions);
            return actions;
        }
        if (notes == null) return checkbox;
        final ChecklistNoteRow row=new ChecklistNoteRow(getSkin(), checkbox, snapshot.getRoot().getDefinitionKey(),
                entry.getMemberId(), notes);
        actionRows.put(entry.getDefinitionKey(),row);
        return row;
    }

    private CheckBox check(final ChecklistSnapshot.Entry entry) {
        final String key = entry.getDefinitionKey();
        final CheckBox box = new CheckBox("", getSkin());
        box.setName("task:" + key); box.getLabel().setWrap(true);
        box.getLabelCell().growX().minWidth(0).padLeft(12); box.left();
        box.setProgrammaticChangeEvents(false);
        boxes.put(key, box);
        box.addListener(new ChangeListener() {
            @Override public void changed(final ChangeEvent event, final Actor actor) {
                final ChecklistSnapshot.Entry current = entries.get(key);
                box.setChecked(current.isComplete());
                if (box.isDisabled()) return;
                final ChecklistNoteRow row = actionRows.get(key);
                if (row != null && current.getMemberId() != null) {
                    if (!row.mayLeave()) return;
                    requestedDefinition = key;
                    requestedLive = current.getLiveKey();
                    requestedRow = row;
                }
                pending = true; updateState(); complete.accept(current.getLiveKey());
            }
        });
        return box;
    }

    private void updateState() {
        if (placeholder != null) placeholder.setText(error == null ? "Loading goal..." : "Goal unavailable");
        if (snapshot != null) {
            if (toggle != null) {
                toggle.setText((expanded ? "-  " : "+  ") + snapshot.getRoot().getTitle());
                int done = 0;
                for (final ChecklistSnapshot.Entry entry : snapshot.getChildren()) if (entry.isComplete()) done++;
                count.setText(done + "/" + snapshot.getChildren().size());
            }
            for (final Map.Entry<String,TextButton> branch : branchHeaders.entrySet()) {
                final String key=branch.getKey();
                branch.getValue().setText((branches.getOrDefault(key,true) ? "-  " : "+  ")
                        + prefix(entries.get(key).getTitle()));
            }
            for (final Map.Entry<String, CheckBox> row : boxes.entrySet()) {
                final ChecklistSnapshot.Entry entry = entries.get(row.getKey());
                final CheckBox box = row.getValue();
                final CheckBox.CheckBoxStyle style = (pending || loading) && !entry.isComplete() ? waitingStyle : normalStyle;
                if (box.getStyle() != style) box.setStyle(style);
                final String text=entry.getTitle();
                final String label=nestedTitles.contains(row.getKey()) ? text.substring(text.indexOf(": ")+2) : text;
                final String title=label + (entry.getQuantity() > 1 ? " x " + entry.getQuantity() : "");
                final ChecklistNoteRow actions = actionRows.get(row.getKey());
                if (actions == null) box.setText(title);
                else actions.title(title);
                box.setChecked(entry.isComplete());
                final boolean active = entry.getStatus() == null || entry.getStatus() == QuestStatus.ACTIVE;
                box.setDisabled(loading || complete == null || pending || entry.isComplete()
                        || entry.getLiveKey() == null || !(entry.canComplete() || snapshot.canStart() && active));
            }
            if (retry != null) {
                final boolean visible = snapshot.getRoot().canComplete() && !snapshot.getRoot().isComplete();
                if (visible != retryShown) {
                    retryShown = visible; retry.setVisible(visible); retryCell.height(visible ? 48 : 0); invalidateHierarchy();
                }
                retry.setDisabled(!visible || loading || pending || complete == null);
            }
        }
        status.setText(error != null ? error : pending ? "Saving..." : loading && snapshot != null ? "Refreshing..." : "");
    }

    private TextButton button(final String title, final String name, final Runnable action) {
        final TextButton button = new TextButton(title, getSkin()); button.setName(name);
        button.addListener(new ChangeListener() {
            @Override public void changed(final ChangeEvent event, final Actor actor) { if (!button.isDisabled()) action.run(); }
        });
        return button;
    }
}
