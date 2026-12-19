package net.wti.ui.controls.focus

import com.badlogic.gdx.Application
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Graphics
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.TextArea
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.utils.viewport.ScreenViewport
import spock.lang.Specification

class VerticalWheelScopeSpec extends Specification {
    private final Application previousApp = Gdx.app
    private final Graphics previousGraphics = Gdx.graphics
    private Stage stage
    private ScrollPane outer
    private ScrollPane inner
    private TextArea editor
    private VerticalWheelScope scope
    private Runnable unregister

    def setup() {
        Gdx.app = Stub(Application) { getType() >> Application.ApplicationType.HeadlessDesktop }
        Gdx.graphics = Stub(Graphics) { getWidth() >> 800; getHeight() >> 600 }
        def viewport = new ScreenViewport() {
            @Override void update(int width, int height, boolean center) {
                setWorldSize(width, height)
                setScreenBounds(0, 0, width, height)
            }
            @Override Vector2 unproject(Vector2 point) {
                point.set(point.x, (getScreenHeight() - point.y) as float)
            }
        }
        stage = new Stage(viewport, Stub(Batch))
        def page = new Group()
        page.setSize(800, 600)
        outer = new ScrollPane(page, new ScrollPane.ScrollPaneStyle())
        outer.setSize(400, 200)
        stage.addActor(outer)
        outer.validate()
        // Leave room in both directions so an escaped wheel event is observable at either limit.
        outer.setScrollY(200)
        outer.updateVisualScroll()
        outer.layout()
        HoverScrollFocus.attach(outer)

        def style = new TextField.TextFieldStyle(font(), Color.WHITE, null, null, null)
        editor = new TextArea('Keep this selection while the editor changes height.', style)
        editor.setPrefRows(4)
        inner = new ScrollPane(editor, new ScrollPane.ScrollPaneStyle())
        inner.setScrollingDisabled(true, false)
        inner.setBounds(20, (50 - page.y) as float, 160, 36)
        page.addActor(inner)
        inner.validate()
        stage.keyboardFocus = editor
        editor.setSelection(0, 4)
        scope = new VerticalWheelScope(outer)
        unregister = scope.register(inner, { inner.maxY > 0 }, { dy ->
            inner.setScrollY((inner.getScrollY() + dy * 18) as float)
        })
        stage.mouseMoved(35, 535)
        assert stage.scrollFocus.is(outer)
        assert stage.hit(35, 65, true).is(editor)
    }

    def cleanup() {
        scope?.close()
        stage?.dispose()
        Gdx.app = previousApp
        Gdx.graphics = previousGraphics
    }

    def 'a fitting editor yields to its parent and an overflowing one retains both limits'() {
        given:
        int caret = editor.cursorPosition
        inner.height = 90
        inner.validate()

        when:
        stage.scrolled(0, 1)

        then:
        inner.maxY == 0
        outer.getScrollY() > 200

        when:
        outer.setScrollY(200)
        inner.height = 36
        inner.validate()
        stage.scrolled(0, -1)

        then:
        inner.maxY > 0
        inner.getScrollY() == 0
        outer.getScrollY() == 200

        when:
        stage.scrolled(0, 1)

        then:
        inner.getScrollY() == 18
        outer.getScrollY() == 200

        when:
        inner.setScrollY(inner.maxY)
        stage.scrolled(0, 1)

        then:
        inner.getScrollY() == inner.maxY
        outer.getScrollY() == 200
        stage.keyboardFocus.is(editor)
        editor.selection == 'Keep'
        editor.cursorPosition == caret

        when:
        inner.height = 90
        inner.validate()
        stage.scrolled(0, -1)

        then:
        outer.getScrollY() < 200
        stage.scrollFocus.is(outer)
    }

    def 'mixed input routes only the horizontal remainder to a capable parent (horizontal=#horizontal)'() {
        given:
        outer.setScrollingDisabled(!horizontal, false)
        outer.validate()

        when:
        stage.scrolled(1, 1)

        then:
        inner.getScrollY() == 18
        outer.getScrollY() == 200
        (outer.getScrollX() > 0) == horizontal

        where:
        horizontal << [true, false]
    }

    def 'only a visible registered surface under the pointer can intercept scrolling'() {
        given:
        def cover = new Actor()
        cover.setBounds(20, 50, 160, 36)
        stage.addActor(cover)

        when:
        stage.scrolled(0, 1)

        then:
        outer.getScrollY() > 200
        inner.getScrollY() == 0

        when:
        cover.remove()
        outer.setScrollY(200)
        scope.register(inner, { true }, { dy -> inner.setScrollY(12) })
        unregister.run()
        stage.scrolled(0, 1)

        then: 'the old removal action cannot unregister a replacement'
        inner.getScrollY() == 12
        outer.getScrollY() == 200

        when:
        scope.close()
        stage.scrolled(0, 1)

        then:
        outer.getScrollY() > 200
    }

    private static BitmapFont font() {
        def data = new BitmapFont.BitmapFontData()
        data.lineHeight = 18
        data.capHeight = 14
        data.spaceXadvance = 8
        (32..126).each { code ->
            data.setGlyph(code, new BitmapFont.Glyph(id: code, xadvance: 8, width: 8, height: 14))
        }
        new BitmapFont(data, new TextureRegion(), false) {
            @Override protected void load(BitmapFont.BitmapFontData ignored) {}
        }
    }
}
