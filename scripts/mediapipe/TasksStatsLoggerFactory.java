/*
 * Local replacement factory for MediaPipe Tasks core. Apache-2.0.
 * Upstream license and notices are retained in the adapted AAR.
 */
package com.google.mediapipe.tasks.core.logging;

import android.content.Context;

public final class TasksStatsLoggerFactory {
    private TasksStatsLoggerFactory() {}

    public static TasksStatsLogger create(Context context, String taskName, String runningMode) {
        return TasksStatsDummyLogger.create(context, taskName, runningMode);
    }
}
