package org.telegram.relay.home;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.relaychat.agent.apps.Util;
import org.relaychat.agent.home.HomeWidgetRules;
import org.telegram.relay.RelayConfig;
import org.telegram.relay.account.RelayAccount;
import org.telegram.relay.mattermost.model.Post;
import org.telegram.relay.mattermost.model.User;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_keyboard;

/**
 * The chat button under a bot's home card announcement (docs relay-home-widgets.md, review decision 12): a post of a
 * bot with {@code props.relay_home {slug, bot?, title?}} gets an inline URL button «На экран «Домой»» / «Add to Home
 * Screen» to {@code relay://home/add?bot=&slug=}, which {@code ChatActivity} hands to {@link RelayHomeUi#handleLink}
 * (no «Open this link?»). Only a bot's own card: the author must be a bot ({@code is_bot}) and the card its own.
 */
public final class RelayHomeChatButton {
    private RelayHomeChatButton() {
    }

    public static void apply(RelayAccount account, Post post, TLRPC.TL_message m) {
        try {
            JsonElement raw = post.props != null ? post.props.get("relay_home") : null;
            if (raw == null || !raw.isJsonObject() || post.userId == null) return;
            JsonObject home = raw.getAsJsonObject();
            String slug = Util.str(home, "slug");
            String bot = Util.str(home, "bot");
            if (slug == null || slug.isEmpty() || (bot != null && !bot.isEmpty() && !bot.equals(post.userId))) return;
            User author = account.cachedUser(post.userId);
            if (author == null || !author.isBot) return;
            TL_keyboard.TL_keyboardInlineButton button = new TL_keyboard.TL_keyboardInlineButton();
            button.text = RelayHomeStrings.current().addToHome();
            TL_keyboard.TL_inlineButtonTypeUrl url = new TL_keyboard.TL_inlineButtonTypeUrl();
            url.url = HomeWidgetRules.addLink(post.userId, slug);
            button.type = url;
            TL_keyboard.TL_keyboardInlineButtonRow row = new TL_keyboard.TL_keyboardInlineButtonRow();
            row.buttons.add(button);
            TLRPC.TL_replyInlineMarkup markup = m.reply_markup instanceof TLRPC.TL_replyInlineMarkup ? (TLRPC.TL_replyInlineMarkup) m.reply_markup : new TLRPC.TL_replyInlineMarkup();
            markup.rows.add(row);
            m.reply_markup = markup;
            m.flags |= TLObject.FLAG_6;
        } catch (Throwable t) {
            RelayConfig.logError(RelayConfig.TAG_BRIDGE, "home button of " + post.id, t);
        }
    }

    /**
     * The Home button's title in the app's current language, or null for any other button: the stored text is the
     * language of the moment the post was converted (rc-2 HOME-001).
     */
    public static String currentTitle(TL_keyboard.KeyboardButtonProto button) {
        final TL_keyboard.TL_inlineButtonTypeUrl url = org.telegram.messenger.utils.tlutils.TLKeyboardHelper.getType(button, TL_keyboard.TL_inlineButtonTypeUrl.class);
        if (url == null || url.url == null || !url.url.startsWith("relay://home/add") || !isHomeLink(url.url)) return null;
        return RelayHomeStrings.current().addToHome();
    }

    /** {@code ChatActivity.didPressBotButton}: a Home button's URL ({@code relay://home/add?bot=&slug=}). */
    public static boolean isHomeLink(String url) {
        return HomeWidgetRules.parseAdd(url) != null;
    }
}
