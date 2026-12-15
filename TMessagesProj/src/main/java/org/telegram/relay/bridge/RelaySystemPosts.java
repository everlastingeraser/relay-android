package org.telegram.relay.bridge;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.relay.mattermost.model.Post;

import java.util.Locale;

/**
 * Mattermost's system posts ("bob joined the channel.") in the app's language (docs/relay/LOCALIZATION.md). The server
 * writes their text in English; its own clients render them from the type and props, as Telegram renders its service
 * messages. In English the server's text stays as it is; in another language the known types are worded from string
 * resources with the same props (usernames as the server writes them), and unknown ones keep the server's text.
 */
final class RelaySystemPosts {
    private RelaySystemPosts() {
    }

    /** The post's text to show: {@code post.message}, or a known system post in the app's language. */
    static String text(Post post) {
        String message = post.message != null ? post.message : "";
        if (!post.isSystemMessage() || english()) {
            return message;
        }
        String localized = localized(post);
        return localized != null ? localized : message;
    }

    private static boolean english() {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        return locale == null || "en".equals(locale.getLanguage());
    }

    private static String localized(Post post) {
        String user = post.prop("username");
        String added = post.prop("addedUsername");
        String removed = post.prop("removedUsername");
        switch (post.type) {
            case "system_join_channel":
                return user != null ? LocaleController.formatString(R.string.RelaySysJoinChannel, user) : null;
            case "system_leave_channel":
                return user != null ? LocaleController.formatString(R.string.RelaySysLeaveChannel, user) : null;
            case "system_add_to_channel":
                return added != null && user != null ? LocaleController.formatString(R.string.RelaySysAddToChannel, added, user) : null;
            case "system_remove_from_channel":
                return removed != null ? LocaleController.formatString(R.string.RelaySysRemoveFromChannel, removed) : null;
            case "system_join_team":
                return user != null ? LocaleController.formatString(R.string.RelaySysJoinTeam, user) : null;
            case "system_leave_team":
                return user != null ? LocaleController.formatString(R.string.RelaySysLeaveTeam, user) : null;
            case "system_add_to_team":
                return added != null && user != null ? LocaleController.formatString(R.string.RelaySysAddToTeam, added, user) : null;
            case "system_header_change": {
                if (user == null) return null;
                String header = post.prop("new_header");
                return header == null || header.isEmpty() ? LocaleController.formatString(R.string.RelaySysHeaderRemoved, user)
                        : LocaleController.formatString(R.string.RelaySysHeaderChange, user, header);
            }
            case "system_purpose_change": {
                if (user == null) return null;
                String purpose = post.prop("new_purpose");
                return purpose == null || purpose.isEmpty() ? LocaleController.formatString(R.string.RelaySysPurposeRemoved, user)
                        : LocaleController.formatString(R.string.RelaySysPurposeChange, user, purpose);
            }
            case "system_displayname_change": {
                String name = post.prop("new_displayname");
                return user != null && name != null ? LocaleController.formatString(R.string.RelaySysDisplayNameChange, user, name) : null;
            }
            case "system_channel_deleted":
                return user != null ? LocaleController.formatString(R.string.RelaySysChannelArchived, user) : null;
            case "system_channel_restored":
                return user != null ? LocaleController.formatString(R.string.RelaySysChannelRestored, user) : null;
            default:
                return null;
        }
    }
}
