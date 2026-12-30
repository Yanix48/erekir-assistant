package erekirassistant.ui;

import arc.scene.style.Drawable;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.layout.Table;
import arc.util.Scaling;
import mindustry.ctype.UnlockableContent;
import mindustry.gen.Icon;
import mindustry.ui.Styles;

/** Shared UI helpers for rendering built-in Mindustry content icons and square category tiles. */
final class UiIcons {
    private UiIcons() {}

    static Drawable of(UnlockableContent content) {
        if (content != null && content.uiIcon != null) {
            return new TextureRegionDrawable(content.uiIcon);
        }
        return Icon.ok;
    }

    static void tileButton(Table grid, UnlockableContent content, String title, String subtitle, Runnable action) {
        tileButton(grid, of(content), title, subtitle, action);
    }

    static void tileButton(Table grid, Drawable icon, String title, String subtitle, Runnable action) {
        grid.button(b -> {
            b.center();
            b.image(icon).size(52f).scaling(Scaling.fit).padBottom(8f).row();
            b.add("[accent]" + title + "[white]").wrap().center().growX().row();
            if (subtitle != null && !subtitle.isEmpty()) {
                b.add("[lightgray]" + subtitle + "[white]").wrap().center().growX().padTop(3f);
            }
        }, Styles.defaultb, action).size(156f, 144f).pad(5f);
    }

    static void iconButton(Table list, UnlockableContent content, String text, Runnable action) {
        iconButton(list, of(content), text, action);
    }

    static void iconButton(Table list, Drawable icon, String text, Runnable action) {
        list.button(b -> {
            b.left().marginLeft(8f).marginRight(8f);
            b.image(icon).size(28f).scaling(Scaling.fit).padRight(10f);
            b.add(text).left().growX().wrap();
        }, Styles.defaultb, action).height(44f);
    }
}
