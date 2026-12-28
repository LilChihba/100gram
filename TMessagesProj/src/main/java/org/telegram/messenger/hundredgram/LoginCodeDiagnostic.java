package org.telegram.messenger.hundredgram;

/** Fixed, non-sensitive diagnostic classifications for the initial auth.sendCode request.
 * No raw server strings or request parameters are returned to the caller. */
public final class LoginCodeDiagnostic {
    private LoginCodeDiagnostic() {}

    public enum Kind {
        API_ID_INVALID, API_ID_PUBLISHED_FLOOD, APP_VERSION_OUTDATED, UPDATE_APP_TO_LOGIN,
        CONNECTION_NOT_INITED, CONNECTION_LAYER_INVALID, AUTH_RESTART, AUTH_KEY_DUPLICATED,
        RECAPTCHA_CHECK_FAILED, RECAPTCHA_CHECK_REQUIRED, INTEGRITY_CHECK_REQUIRED, INTEGRITY_CHECK_FAILED,
        PHONE_NUMBER_INVALID, PHONE_NUMBER_FLOOD, PHONE_PASSWORD_FLOOD, PHONE_NUMBER_BANNED,
        FLOOD_WAIT, CANCELLED_REQUEST, LOCAL_NO_RESULT, RPC_REJECTED_406, OTHER_RPC_ERROR,
        NO_RESPONSE, UNEXPECTED_RESPONSE
    }

    public enum Connection { CONNECTING, WAITING_FOR_NETWORK, CONNECTED, CONNECTING_TO_PROXY, UPDATING, UNKNOWN }

    public static Kind classify(int code, String raw) {
        if (code == -1000) return Kind.LOCAL_NO_RESULT;
        if (code == -2000) return Kind.CANCELLED_REQUEST;
        if (raw != null) {
            switch (raw) {
                case "API_ID_INVALID": return Kind.API_ID_INVALID;
                case "API_ID_PUBLISHED_FLOOD": return Kind.API_ID_PUBLISHED_FLOOD;
                case "APP_VERSION_OUTDATED": return Kind.APP_VERSION_OUTDATED;
                case "UPDATE_APP_TO_LOGIN": return Kind.UPDATE_APP_TO_LOGIN;
                case "CONNECTION_NOT_INITED": return Kind.CONNECTION_NOT_INITED;
                case "CONNECTION_LAYER_INVALID": return Kind.CONNECTION_LAYER_INVALID;
                case "AUTH_RESTART": return Kind.AUTH_RESTART;
                case "AUTH_KEY_DUPLICATED": return Kind.AUTH_KEY_DUPLICATED;
                case "RECAPTCHA_CHECK_FAILED": return Kind.RECAPTCHA_CHECK_FAILED;
                case "INTEGRITY_CHECK_FAILED": return Kind.INTEGRITY_CHECK_FAILED;
                case "PHONE_NUMBER_INVALID": return Kind.PHONE_NUMBER_INVALID;
                case "PHONE_NUMBER_FLOOD": return Kind.PHONE_NUMBER_FLOOD;
                case "PHONE_PASSWORD_FLOOD": return Kind.PHONE_PASSWORD_FLOOD;
                case "PHONE_NUMBER_BANNED": return Kind.PHONE_NUMBER_BANNED;
                case "CANCELLED_REQUEST": return Kind.CANCELLED_REQUEST;
                default:
                    if (raw.startsWith("FLOOD_WAIT_")) return Kind.FLOOD_WAIT;
                    if (raw.startsWith("RECAPTCHA_CHECK_")) return Kind.RECAPTCHA_CHECK_REQUIRED;
                    if (raw.startsWith("INTEGRITY_CHECK_CLASSIC_")) return Kind.INTEGRITY_CHECK_REQUIRED;
            }
        }
        return code == 406 ? Kind.RPC_REJECTED_406 : Kind.OTHER_RPC_ERROR;
    }

    // Mirrors the public ConnectionsManager ConnectionState constants. Tested on the host.
    public static Connection connection(int state) {
        switch (state) {
            case 1: return Connection.CONNECTING;
            case 2: return Connection.WAITING_FOR_NETWORK;
            case 3: return Connection.CONNECTED;
            case 4: return Connection.CONNECTING_TO_PROXY;
            case 5: return Connection.UPDATING;
            default: return Connection.UNKNOWN;
        }
    }

    /** UI-thread-only lifetime token, independent from MTProto request IDs. */
    public static final class Attempt {
        private long generation;
        public long begin() { return ++generation; }
        public void cancel() { generation++; }
        public boolean isCurrent(long attempt) { return attempt != 0 && generation == attempt; }
    }
}
