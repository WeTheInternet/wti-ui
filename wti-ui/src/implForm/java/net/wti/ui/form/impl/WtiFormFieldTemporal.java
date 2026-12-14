package net.wti.ui.form.impl;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import net.wti.ui.form.api.FieldType;
import net.wti.ui.gdx.theme.GdxTheme;
import xapi.fu.In1;
import xapi.fu.In1Out1;
import xapi.fu.Out1;

/// A required date or time with an independent text draft. Attach to a WtiForm
/// like any other Table. Apply and Enter submit a changed, valid value once.
/// Escape reloads the binding. Traversal and focus loss leave drafts alone.
/// Add pure validators for application-specific bounds. Use on the render thread.
public final class WtiFormFieldTemporal<T> extends WtiFormField<T> {
    public enum State { EMPTY, INCOMPLETE, INVALID, VALID }

    private final TextField editor;
    private final String pattern;
    private final In1Out1<String, T> parse;
    private final In1Out1<T, String> format;
    private T accepted;
    private T candidate;
    private State state;

    /// Choose the caller's numeric date order, e.g. yyyy-MM-dd, MM/dd/yyyy or dd.MM.yyyy.
    public static WtiFormFieldTemporal<FormDate> date(final GdxTheme theme, final String pattern,
                                                      final Out1<FormDate> getter, final In1<FormDate> setter) {
        if (!pattern.matches("(yyyy|MM|dd)[./-](yyyy|MM|dd)[./-](yyyy|MM|dd)")
                || !pattern.contains("yyyy") || !pattern.contains("MM") || !pattern.contains("dd")) {
            throw new IllegalArgumentException("Expected yyyy, MM and dd separated by /, . or -");
        }
        return new WtiFormFieldTemporal<>(theme, FieldType.date, getter, setter, pattern,
                text -> new FormDate(part(text, pattern, "yyyy"), part(text, pattern, "MM"), part(text, pattern, "dd")),
                date -> pattern.replace("yyyy", padded(date.year, 4))
                        .replace("MM", padded(date.month, 2)).replace("dd", padded(date.day, 2)));
    }

    /// A 24-hour wall time in whole minutes since midnight, 0 through 1439.
    public static WtiFormFieldTemporal<Integer> time(final GdxTheme theme, final Out1<Integer> getter,
                                                     final In1<Integer> setter) {
        return new WtiFormFieldTemporal<>(theme, FieldType.time, getter, setter, "HH:mm", text -> {
            final int hours = Integer.parseInt(text.substring(0, 2));
            final int minutes = Integer.parseInt(text.substring(3));
            return hours < 24 && minutes < 60 ? hours * 60 + minutes : null;
        }, value -> {
            if (value < 0 || value >= 1440) {
                throw new IllegalArgumentException("Expected 0 through 1439 minutes");
            }
            return padded(value / 60, 2) + ":" + padded(value % 60, 2);
        });
    }

    private static int part(final String text, final String pattern, final String token) {
        final int start = pattern.indexOf(token);
        return Integer.parseInt(text.substring(start, start + token.length()));
    }

    private static String padded(final int value, final int width) {
        final String digits = Integer.toString(value);
        return "0000".substring(0, width - digits.length()) + digits;
    }

    private WtiFormFieldTemporal(final GdxTheme theme, final FieldType type, final Out1<T> getter, final In1<T> setter,
                                 final String pattern, final In1Out1<String, T> parse, final In1Out1<T, String> format) {
        super(theme, type, getter, setter);
        this.pattern = pattern;
        this.parse = parse;
        this.format = format;
        editor = new TextField("", theme.getSkin());
        editor.setMessageText(pattern);
        editor.setProgrammaticChangeEvents(true);
        final TextButton apply = new TextButton("Apply", theme.getSkin());
        add(editor).minWidth(0).growX();
        add(apply).padLeft(6);
        row();
        errorMessage.setWrap(true);
        add(errorMessage).colspan(2).growX().left();
        editor.addListener(new ChangeListener() {
            @Override
            public void changed(final ChangeEvent event, final Actor actor) {
                inspect();
            }
        });
        apply.addListener(new ChangeListener() {
            @Override
            public void changed(final ChangeEvent event, final Actor actor) {
                event.cancel(); // Apply is a momentary action, never a toggle.
                commit();
            }
        });
        addCaptureListener(new InputListener() {
            @Override
            public boolean keyDown(final InputEvent event, final int key) {
                if (key == Keys.ESCAPE) {
                    cancel();
                } else if (event.getTarget() == editor && (key == Keys.ENTER || key == Keys.NUMPAD_ENTER)) {
                    commit();
                } else {
                    return false;
                }
                event.stop();
                return true;
            }

            @Override
            public boolean keyTyped(final InputEvent event, final char character) {
                if (event.getTarget() == editor && (character == '\r' || character == '\n')) {
                    event.stop();
                    return true;
                }
                return false;
            }
        });
        cancel();
    }

    /// The raw draft control for focus, selection and editing.
    public TextField getEditor() {
        return editor;
    }

    /// Validate the current draft against the new bound immediately.
    @Override
    public void addValidator(final In1Out1<T, String> validator) {
        super.addValidator(validator);
        inspect();
    }

    /// The last validation result. Commit always rechecks dynamic bounds.
    public State getState() {
        return state;
    }

    /// Discard the draft and reread the current value without calling the setter.
    public void cancel() {
        accepted = getter.out1();
        final String text = accepted == null ? "" : format.io(accepted);
        if (text.equals(editor.getText())) {
            inspect();
        } else {
            editor.setText(text);
        }
    }

    /// Return true for a valid draft, including an unchanged value.
    public boolean commit() {
        inspect();
        if (state != State.VALID) {
            if (state == State.EMPTY) {
                errorMessage.setText("Enter " + pattern);
            }
            return false;
        }
        if (!candidate.equals(accepted)) {
            final T value = candidate;
            setter.in(value);
            accepted = value;
        }
        return true;
    }

    private void inspect() {
        final String text = editor.getText();
        candidate = null;
        if (text.isEmpty()) {
            state = State.EMPTY;
            errorMessage.setText("");
            return;
        }
        if (!matchesPrefix(text)) {
            state = State.INVALID;
        } else if (text.length() < pattern.length()) {
            state = State.INCOMPLETE;
        } else {
            try {
                candidate = parse.io(text);
            } catch (IllegalArgumentException invalidDate) {
                candidate = null;
            }
            if (candidate != null) {
                state = validate(candidate) ? State.VALID : State.INVALID;
                return;
            }
            state = State.INVALID;
        }
        errorMessage.setText((state == State.INCOMPLETE ? "Complete " : "Invalid ") + pattern);
    }

    private boolean matchesPrefix(final String text) {
        if (text.length() > pattern.length()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            final char expected = pattern.charAt(i);
            final char actual = text.charAt(i);
            if (Character.isLetter(expected) ? actual < '0' || actual > '9' : actual != expected) {
                return false;
            }
        }
        return true;
    }
}
