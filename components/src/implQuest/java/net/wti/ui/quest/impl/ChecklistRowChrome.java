package net.wti.ui.quest.impl;

import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.BaseDrawable;
import com.badlogic.gdx.utils.Align;

/** Checklist titles read as text without replacing their existing interactive actors. */
final class ChecklistRowChrome {
    private ChecklistRowChrome() {}

    static void flattenTitle(final TextButton button, final Skin skin) {
        button.setStyle(titleStyle(button.getStyle(), skin.get(Label.LabelStyle.class)));
        // Keep the text in the same position when Scene2D swaps background drawables.
        button.pad(0, 4, 0, 4);
        button.getLabelCell().growX().minWidth(0);
        button.getLabel().setAlignment(Align.left);
        button.getLabel().setWrap(true);
    }

    static TextButton.TextButtonStyle titleStyle(final TextButton.TextButtonStyle source,
                                                 final Label.LabelStyle label) {
        final TextButton.TextButtonStyle style = new TextButton.TextButtonStyle(source);
        style.font = label.font;
        style.fontColor = label.fontColor;
        style.up = null;
        style.checked = null;
        // A no-op drawable stops disabled rows from falling back to enabled hover/focus feedback.
        style.disabled = new BaseDrawable();
        style.over = source.over != null ? source.over : source.up;
        style.focused = source.focused != null ? source.focused : style.over;
        return style;
    }
}
