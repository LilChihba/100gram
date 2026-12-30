package org.telegram.ui.hundredgram;

import org.telegram.ui.ActionBar.BaseFragment;
import java.util.Map;

/**
 * Trusted implementations are reviewed and compiled into the client. Never import a class
 * name or binary from a document. Callbacks run on the UI thread, including initial replay.
 */
public interface NativeModule {
    String capability();
    void enable(Map<String,String> options);
    void disable();
    default void resume(BaseFragment screen) {}
    default void pause(BaseFragment screen) {}
}
