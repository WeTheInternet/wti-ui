package net.wti.ui.modelbind

import com.badlogic.gdx.Application
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Graphics
import com.badlogic.gdx.Input
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.InputListener
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.ui.VerticalGroup
import com.badlogic.gdx.scenes.scene2d.utils.BaseDrawable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import net.wti.ui.controls.focus.KeyboardFocusScope
import spock.lang.Specification
import xapi.annotation.model.IsModel
import xapi.fu.Do
import xapi.model.X_Model
import xapi.model.api.Model
import xapi.model.api.ModelList

import java.util.function.BiConsumer
import java.util.function.Consumer
import java.util.function.Function

@IsModel(modelType = 'bindingItem')
interface BindingItem extends Model {
    String getTitle()
    void setTitle(String title)
}

class ModelListBindingSpec extends Specification {
    private final previousApp = Gdx.app
    private final previousGraphics = Gdx.graphics
    private final previousInput = Gdx.input
    private Stage stage
    private KeyboardFocusScope scope
    private ModelListBinding<BindingItem, TextField> binding
    private List<String> updates = []

    def setup() {
        Gdx.app = Stub(Application) { getType() >> Application.ApplicationType.HeadlessDesktop }
        Gdx.graphics = Stub(Graphics) { getWidth() >> 800; getHeight() >> 600 }
        Gdx.input = Stub(Input)
        def viewport = new ScreenViewport() {
            @Override void update(int width, int height, boolean center) {
                setWorldSize(width, height)
                setScreenBounds(0, 0, width, height)
            }
        }
        stage = new Stage(viewport, Stub(Batch))
        scope = new KeyboardFocusScope(stage)
        def data = new BitmapFont.BitmapFontData()
        data.lineHeight = 18
        data.capHeight = 14
        data.spaceXadvance = 8
        (32..126).each { code ->
            data.setGlyph(code, new BitmapFont.Glyph(id: code, xadvance: 8, width: 8, height: 14))
        }
        def font = new BitmapFont(data, new TextureRegion(), false) {
            @Override protected void load(BitmapFont.BitmapFontData ignored) {}
        }
        def style = new TextField.TextFieldStyle(font, Color.WHITE, new BaseDrawable(), null, new BaseDrawable())
        binding = new ModelListBinding<BindingItem, TextField>(
                { it.key.id } as Function,
                { id ->
                    def field = new TextField('', style)
                    field.name = id
                    field
                } as Function,
                { field, member ->
                    updates << member.title
                    field.userObject = member
                    if (!field.hasKeyboardFocus()) {
                        field.text = member.title
                    }
                } as BiConsumer)
        stage.addActor(binding.view)
    }

    def cleanup() {
        binding?.dispose()
        scope?.dispose()
        stage?.dispose()
        Gdx.app = previousApp
        Gdx.graphics = previousGraphics
        Gdx.input = previousInput
    }

    private static BindingItem item(String id, String title, String namespace = 'demo') {
        def member = X_Model.create(BindingItem)
        member.key = X_Model.newKey(namespace, 'bindingItem', id)
        member.title = title
        member
    }

    private static ModelList<BindingItem> items(BindingItem... members) {
        def list = X_Model.create(ModelList)
        list.setModelType(BindingItem)
        members.each { list.add(it) }
        list
    }

    def 'typing stays with the same ID across removal, append and reordering, including Tab order'() {
        given:
        def a = item('a', 'Alpha')
        def b = item('b', 'Beta')
        def c = item('c', 'Gamma')
        def list = items(a, b, c)
        binding.setList(list)
        def field = binding.view.findActor('b')
        stage.keyboardFocus = field
        field.selectAll()
        stage.keyTyped('x' as char)

        when:
        list.remove(a)
        list.add(item('d', 'Delta'))
        stage.act(0f)

        then:
        binding.view.children*.name == ['b', 'c', 'd']
        stage.keyboardFocus.is(field)
        field.text == 'x'
        b.title == 'Beta'

        when:
        binding.setList(items(c, b, a))
        stage.keyTyped('y' as char)

        then:
        binding.view.children*.name == ['c', 'b', 'a']
        stage.keyboardFocus.is(field)
        field.text == 'xy'
        binding.view.findActor('c').text == 'Gamma'
        b.title == 'Beta'

        when:
        stage.keyDown(Input.Keys.TAB)
        stage.keyTyped('\t' as char)
        stage.keyUp(Input.Keys.TAB)

        then:
        stage.keyboardFocus.is(binding.view.findActor('a'))
    }

    def 'member edits coalesce, replacements rebind by identity, and removed models go quiet'() {
        given:
        def first = item('a', 'First')
        def second = item('a', 'Second')
        def list = items(first)
        binding.setList(list)
        def field = binding.view.findActor('a')

        when:
        first.title = 'Interim'
        first.title = 'Latest'
        stage.act(0f)

        then:
        updates == ['First', 'Latest']
        field.text == 'Latest'

        when:
        list.add(second)
        stage.act(0f)
        first.title = 'Stale'
        stage.act(0f)

        then:
        updates == ['First', 'Latest', 'Second']
        binding.view.findActor('a').is(field)
        field.userObject.is(second)

        when:
        stage.keyboardFocus = field
        list.remove(second)
        stage.act(0f)
        second.title = 'Detached'
        stage.act(0f)

        then:
        updates.last() == 'Second'
        binding.view.children.size == 0
        stage.keyboardFocus == null
    }

    def 'duplicate logical IDs are rejected before the current binding changes'() {
        given:
        def member = item('one', 'Existing')
        binding.setList(items(member))

        when:
        binding.setList(items(member, item('one', 'Other', 'elsewhere')))

        then:
        thrown(IllegalArgumentException)

        when:
        member.title = 'Retained'
        stage.act(0f)

        then:
        binding.view.findActor('one').text == 'Retained'
    }

    def 'explicit refresh handles direct map changes and a cleared list'() {
        given:
        def a = item('a', 'Alpha')
        def b = item('b', 'Beta')
        def list = items(a, b)
        binding.setList(list)
        def field = binding.view.findActor('a')

        when:
        list.models().remove(a.key)
        list.models().put(a.key, a)
        binding.refresh()

        then:
        binding.view.children*.name == ['b', 'a']
        binding.view.findActor('a').is(field)

        when:
        list.clear()
        binding.refresh()

        then:
        binding.view.children.size == 0
    }

    def 'the editing row applies to the latest instance and cancel restores its value'() {
        given:
        def old = item('same', 'Old')
        def latest = item('same', 'Latest')
        binding.setList(items(old))
        TextField field = binding.view.findActor('same')
        field.addCaptureListener(new InputListener() {
            @Override boolean keyDown(InputEvent event, int key) {
                if (key == Input.Keys.ENTER) {
                    field.userObject.title = field.text
                } else if (key == Input.Keys.ESCAPE) {
                    field.text = field.userObject.title
                } else {
                    return false
                }
                event.stop()
                return true
            }
        })
        stage.keyboardFocus = field
        field.selectAll()

        when:
        stage.keyTyped('x' as char)
        binding.setList(items(latest))

        then:
        stage.keyboardFocus.is(field)
        field.text == 'x'
        latest.title == 'Latest'

        when:
        stage.keyDown(Input.Keys.ESCAPE)
        stage.keyUp(Input.Keys.ESCAPE)

        then:
        field.text == 'Latest'

        when:
        field.selectAll()
        stage.keyTyped('y' as char)
        stage.keyDown(Input.Keys.ENTER)
        stage.keyUp(Input.Keys.ENTER)
        stage.act(0f)

        then:
        latest.title == 'y'
        old.title == 'Old'
    }

    def 'nested bindings live through moves and same-ID updates and release once per removed row'() {
        given:
        def releases = []
        def nestedItems = items(item('child', 'Child'))
        def parent = new ModelListBinding<BindingItem, VerticalGroup>(
                { it.key.id } as Function,
                { id ->
                    def nested = new ModelListBinding<BindingItem, Actor>(
                            { it.key.id } as Function,
                            { new Actor() } as Function,
                            { actor, child -> actor.name = child.title } as BiConsumer)
                    nested.view.name = id
                    nested.view.userObject = nested
                    nested.view
                } as Function,
                { row, member -> row.userObject.setList(nestedItems) } as BiConsumer,
                { row ->
                    assert row.parent == null
                    releases << row.name
                    row.userObject.dispose()
                } as Consumer)
        stage.addActor(parent.view)
        def a = item('a', 'Alpha')
        parent.setList(items(a, item('b', 'Beta')))
        def first = parent.view.findActor('a')
        def second = parent.view.findActor('b')

        when:
        def reordered = items(item('b', 'Updated'), a)
        parent.setList(reordered)
        nestedItems.add(item('extra', 'Extra'))
        stage.act(0f)

        then:
        releases.empty
        parent.view.children[0].is(second)
        parent.view.children[1].is(first)
        second.children.size == 2

        when:
        reordered.remove(a)
        stage.act(0f)
        parent.setList(items(item('c', 'Gamma')))
        parent.setList(null)
        parent.setList(null)

        then:
        releases == ['a', 'b', 'c']
        first.children.size == 0
        second.children.size == 0

        when:
        parent.setList(items(item('d', 'Delta')))
        def last = parent.view.findActor('d')
        parent.dispose()
        parent.dispose()

        then:
        releases == ['a', 'b', 'c', 'd']
        last.children.size == 0

        cleanup:
        parent?.dispose()
    }

    def 'each list and member subscription is released exactly once'() {
        given:
        def unsubscribeList = Mock(Do)
        def unsubscribeMember = Mock(Do)
        def member = Stub(BindingItem) {
            getKey() >> X_Model.newKey('demo', 'bindingItem', 'one')
            getTitle() >> 'First'
            onGlobalChange(_) >> unsubscribeMember
        }
        def backing = items(member)
        def list = Stub(ModelList) {
            getModels() >> backing.models()
            iterator() >> { backing.iterator() }
            onGlobalChange(_) >> unsubscribeList
        }

        when:
        binding.setList(list)
        binding.refresh()
        binding.setList(items(member))

        then:
        1 * unsubscribeList.done()
        0 * unsubscribeMember.done()

        when:
        binding.dispose()
        binding.dispose()

        then:
        1 * unsubscribeMember.done()
        0 * unsubscribeList.done()
    }

    def 'disposal disconnects the list and member even with a pending edit'() {
        given:
        def old = items(item('old', 'Old'))
        def current = item('new', 'New')
        def list = items(current)
        binding.setList(old)
        binding.setList(list)

        when:
        old.add(item('later', 'Later'))
        current.title = 'Pending'
        binding.dispose()
        binding.dispose()
        list.add(item('last', 'Last'))
        stage.act(0f)

        then:
        binding.view.children.size == 0
        updates == ['Old', 'New']
    }
}
