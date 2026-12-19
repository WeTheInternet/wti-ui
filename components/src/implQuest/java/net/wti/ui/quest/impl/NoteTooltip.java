package net.wti.ui.quest.impl;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.TextTooltip;
import com.badlogic.gdx.scenes.scene2d.utils.FocusListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;

/** Note control hints use normal Scene2D tooltip layout, with contrast against any editor content. */
final class NoteTooltip extends TextTooltip {
    private static final String STYLE_KEY = "lifequest-note-tooltip";
    private boolean pointerInside, focused;

    static void attach(Actor actor, Skin skin, String text, boolean instant) {
        final NoteTooltip hint = new NoteTooltip(text, skin, instant);
        actor.addListener(hint);
        actor.addListener(new FocusListener() {
            @Override public void keyboardFocusChanged(FocusEvent event, Actor current, boolean gained) {
                if (event.getTarget()!=actor) return;
                hint.focused=gained;
                if (gained && !hint.pointerInside && actor.getStage()!=null) {
                    final InputEvent anchor = new InputEvent();
                    anchor.setListenerActor(actor);
                    hint.showAtFocus(anchor, actor);
                } else if (!gained && !hint.pointerInside) hint.hide();
            }
        });
    }

    private NoteTooltip(String text, Skin skin, boolean instant) {
        super(text, style(skin));
        setInstant(instant);
        getContainer().setTouchable(Touchable.disabled);
        getContainer().pad(7, 12, 7, 12);
    }

    private void showAtFocus(InputEvent anchor, Actor actor) {
        super.enter(anchor, actor.getWidth()/2, actor.getHeight()/2, -1, null);
    }

    @Override public void enter(InputEvent event, float x, float y, int pointer, Actor from) {
        if (pointer==-1) pointerInside=true;
        super.enter(event,x,y,pointer,from);
    }

    @Override public void exit(InputEvent event, float x, float y, int pointer, Actor to) {
        if (pointer!=-1 || to!=null && to.isDescendantOf(event.getListenerActor())) return;
        pointerInside=false;
        if (!focused) super.exit(event,x,y,pointer,to);
    }

    @Override public boolean touchDown(InputEvent event, float x, float y, int pointer, int button) {
        hide();
        return false;
    }

    private static TextTooltipStyle style(Skin skin) {
        final TextTooltipStyle existing = skin.optional(STYLE_KEY, TextTooltipStyle.class);
        if (existing!=null) return existing;
        final Label.LabelStyle label = new Label.LabelStyle(skin.get(TextTooltipStyle.class).label);
        label.fontColor = new Color(Color.WHITE);
        final Pixmap pixel = new Pixmap(1,1,Pixmap.Format.RGBA8888);
        final Texture texture;
        try {
            pixel.setColor(0x202633ff);
            pixel.fill();
            texture=new Texture(pixel);
        } finally {
            pixel.dispose();
        }
        skin.add(STYLE_KEY,texture,Texture.class);
        final TextTooltipStyle styled = new TextTooltipStyle(label,new TextureRegionDrawable(new TextureRegion(texture)));
        skin.add(STYLE_KEY,styled,TextTooltipStyle.class);
        return styled;
    }
}
