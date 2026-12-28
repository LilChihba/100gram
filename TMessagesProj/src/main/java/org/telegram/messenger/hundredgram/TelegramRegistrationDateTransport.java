package org.telegram.messenger.hundredgram;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Native inline query, not an inline-result send, bot chat, web view or external HTTP client.
 * Construct only after in-app consent. Do not retain bot results or insert users into caches.
 */
public final class TelegramRegistrationDateTransport implements ManualRegistrationLookup.Transport<TLRPC.InputUser> {
    private final ConnectionsManager connections;
    private int request;
    private boolean cancelled;

    public TelegramRegistrationDateTransport(int account) {
        connections = ConnectionsManager.getInstance(account);
    }

    @Override public void resolve(Consumer<TLRPC.InputUser> complete) {
        if (cancelled) return;
        TLRPC.TL_contacts_resolveUsername req = new TLRPC.TL_contacts_resolveUsername();
        req.username = ManualRegistrationLookup.BOT_USERNAME;
        request = connections.sendRequest(req, (response, error) -> {
            TLRPC.InputUser found = null;
            if (error == null && response instanceof TLRPC.TL_contacts_resolvedPeer) {
                TLRPC.TL_contacts_resolvedPeer resolved = (TLRPC.TL_contacts_resolvedPeer) response;
                if (resolved.peer instanceof TLRPC.TL_peerUser &&
                        resolved.peer.user_id == ManualRegistrationLookup.BOT_ID) {
                    for (TLRPC.User user : resolved.users) {
                        if (user.id == ManualRegistrationLookup.BOT_ID && user.bot && !user.deleted && !user.min && !user.scam && !user.fake &&
                                user.access_hash != 0 &&
                                ManualRegistrationLookup.BOT_USERNAME.equalsIgnoreCase(user.username) &&
                                user.bot_inline_placeholder != null && !user.bot_inline_geo) {
                            TLRPC.TL_inputUser input = new TLRPC.TL_inputUser();
                            input.user_id = user.id;
                            input.access_hash = user.access_hash;
                            found = input;
                            break;
                        }
                    }
                }
            }
            final TLRPC.InputUser bot = found;
            AndroidUtilities.runOnUIThread(() -> {
                if (cancelled) return;
                request = 0;
                complete.accept(bot);
            });
        }, ConnectionsManager.RequestFlagFailOnServerErrors | ConnectionsManager.RequestFlagDoNotWaitFloodWait);
    }

    @Override public void query(TLRPC.InputUser bot, String text, Consumer<List<String>> complete) {
        if (cancelled) return;
        TLRPC.TL_messages_getInlineBotResults req = new TLRPC.TL_messages_getInlineBotResults();
        req.bot = bot;
        req.peer = new TLRPC.TL_inputPeerEmpty();
        req.flags = 0;
        req.query = text;
        req.offset = "";
        request = connections.sendRequest(req, (response, error) -> {
            final ArrayList<String> texts = new ArrayList<>();
            if (error == null && response instanceof TLRPC.messages_BotResults) {
                TLRPC.messages_BotResults results = (TLRPC.messages_BotResults) response;
                // Do not open authorization switches/links or process response users/entities.
                if (results.switch_pm == null && results.switch_webview == null &&
                        results.results.size() <= ManualRegistrationLookup.MAX_RESULTS) {
                    for (TLRPC.BotInlineResult item : results.results) {
                        if (item.send_message instanceof TLRPC.TL_botInlineMessageText &&
                                item.send_message.message != null &&
                                item.send_message.message.length() <= ManualRegistrationLookup.MAX_TEXT) {
                            texts.add(item.send_message.message);
                        }
                    }
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (cancelled) return;
                request = 0;
                complete.accept(texts);
            });
        }, ConnectionsManager.RequestFlagFailOnServerErrors | ConnectionsManager.RequestFlagDoNotWaitFloodWait);
    }

    @Override public void cancel() {
        cancelled = true;
        if (request != 0) {
            connections.cancelRequest(request, true);
            request = 0;
        }
    }
}
