package eu.darken.bluemusic.common.permissions

enum class PermissionState {
    /** Granted, or not a runtime permission on this API level. */
    GRANTED,

    /** Never asked: the system dialog will show. */
    CAN_ASK,

    /** Denied before, the system dialog will show again. */
    CAN_ASK_RATIONALE,

    /** Android won't show the dialog again: only the settings page can grant it. */
    BLOCKED,
}
