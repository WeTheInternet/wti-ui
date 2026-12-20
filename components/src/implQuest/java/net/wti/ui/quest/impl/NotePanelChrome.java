package net.wti.ui.quest.impl;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Cell;
import com.badlogic.gdx.scenes.scene2d.ui.Button;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextArea;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;

/** Compact presentation only. The composer owns the draft, transport, and acknowledgement. */
final class NotePanelChrome {
    private final Table detail, form;
    private final TextArea body;
    private final Label status;
    private final TextButton unfold;
    private final Button reload;
    private final Button save, cancel, closePanel;
    private boolean editing;
    private final Cell<Table> formSlot;
    private final Cell<Label> statusSlot;
    private float editorWidth, viewportHeight;

    NotePanelChrome(final Table detail, final TextArea body, final Label status, final Runnable submit,
                    final Runnable refresh, final Runnable close, final Runnable cancelDraft,
                    final Runnable controls) {
        this.detail=detail; this.body=body; this.status=status;
        final Skin skin=detail.getSkin();
        form=new Table(skin);
        final Table strip=new Table(skin);
        // The host currently presents an LTR interface and exposes no layout direction.
        strip.left().padLeft(12);
        unfold=icon(skin,"+ Note","Add note","note-pane-add",()->{
            showForm(true);controls.run();
        });
        reload=NoteToolbarIcon.create(skin,NoteToolbarIcon.Kind.RELOAD,"Reload notes",refresh);
        save=NoteToolbarIcon.create(skin,NoteToolbarIcon.Kind.SAVE,"Save",submit);
        cancel=NoteToolbarIcon.create(skin,NoteToolbarIcon.Kind.CANCEL,"Cancel",cancelDraft);
        closePanel=NoteToolbarIcon.create(skin,NoteToolbarIcon.Kind.CANCEL,"Close subquest",close);
        strip.add(closePanel).minSize(48);
        strip.add(unfold).size(96,48);
        strip.add(reload).minSize(48);
        detail.add(strip).growX().minWidth(0).row();
        formSlot=detail.add((Table)null).growX().minWidth(0);detail.row();
        statusSlot=detail.add((Label)null).growX().minWidth(0);detail.row();

        form.add(body).growX().minWidth(0).minHeight(80).padBottom(4).row();
        addInlineActions(form, save, cancel);
        refreshToolbar();
    }

    boolean isAdding() { return formSlot.getActor()!=null; }

    void showForm(final boolean value) {
        final Stage stage=detail.getStage();
        if (!value && stage!=null && stage.getKeyboardFocus()==body) stage.setKeyboardFocus(null);
        formSlot.setActor(value ? form : null);
        refreshToolbar();
        detail.invalidateHierarchy();
        if (value && stage!=null) {
            form.setZIndex(1);
            stage.setKeyboardFocus(body);
            revealEditor(form);
        }
    }

    void focusAdd() {
        final Stage stage=unfold.getStage();
        if (stage!=null && !unfold.isDisabled()) stage.setKeyboardFocus(unfold);
    }

    void apply(boolean blocked, boolean canAdd, boolean canSubmit, boolean pending, boolean editing) {
        unfold.setDisabled(blocked || !canAdd || formSlot.getActor()!=null);
        reload.setDisabled(blocked);
        save.setDisabled(!canSubmit);
        cancel.setDisabled(pending);
        if (this.editing!=editing) {
            this.editing=editing;
            refreshToolbar();
        }
    }

    // Only follow a focused row on resize. Normal scrolling belongs to the user.
    void checkResize(Actor editor) {
        final Stage stage=editor.getStage();
        final Actor focus=stage==null ? null : stage.getKeyboardFocus();
        if (focus==null || !focus.isDescendantOf(editor)) return;
        final ScrollPane pane=editor.firstAscendant(ScrollPane.class);
        if (pane!=null && (editorWidth!=editor.getWidth() || viewportHeight!=pane.getHeight())) {
            revealEditor(editor);
        }
    }

    // Focus reveals the field alone. Include its actions when both fit in the viewport.
    void revealEditor(Actor editor) {
        final ScrollPane pane=editor.firstAscendant(ScrollPane.class);
        if (pane==null) return;
        pane.validate();
        editorWidth=editor.getWidth();
        viewportHeight=pane.getHeight();
        final Actor content=pane.getActor();
        if (content==null || !editor.isDescendantOf(content) || editor.getHeight()>pane.getScrollHeight()) return;
        // Scene2D coordinates start at the bottom, while scrollY starts at the top.
        final float bottom=content.getHeight()-editor.localToAscendantCoordinates(content,new Vector2()).y;
        pane.setScrollY(MathUtils.clamp(pane.getScrollY(),bottom-pane.getScrollHeight(),bottom-editor.getHeight()));
        pane.updateVisualScroll();
    }

    private void refreshToolbar() {
        final boolean canClose = !isAdding() && !editing;
        closePanel.setVisible(canClose);
        closePanel.setDisabled(!canClose);
    }

    /** Keep textbox actions inside its scrolling row, not in the notes header. */
    static void addInlineActions(final Table row, final Button... actions) {
        final Table strip = new Table(row.getSkin());
        strip.left();
        for (final Button action : actions) {
            strip.add(action).minSize(48);
        }
        row.add(strip).growX().minWidth(0).row();
    }

    void status(final String text) {
        statusSlot.setActor(text.isEmpty() ? null : status);
        detail.invalidateHierarchy();
    }

    private static TextButton icon(final Skin skin, final String glyph, final String description,
                                   final String actorName, final Runnable action) {
        final TextButton button=new TextButton(glyph,skin);
        button.setName(actorName);
        NoteTooltip.attachAbove(button,skin,description,false);
        button.addListener(new ChangeListener() {
            @Override public void changed(ChangeEvent event, Actor actor) { action.run(); }
        });
        return button;
    }
}
