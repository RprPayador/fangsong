package com.ruisui.fangsong.core;

/**
 * Click routing for the real Samsung Notes toolbar entry.
 *
 * The entry has two distinct tap regions: the main area toggles the master
 * conversion switch, and the explicit "详情" button expands the detail panel
 * anchored to the entry. Turning the master switch on opens the panel so the
 * first tap exposes the settings, while turning it off closes the panel. The
 * detail button only controls the panel and never toggles conversion.
 */
public final class ToolbarEntryModel {
    public enum Action { TOGGLE_MASTER, OPEN_DETAILS, NONE }

    private boolean detailsOpen;

    public Action onMainClick(ConversionSettings settings) {
        if (settings == null) return Action.NONE;
        if (!settings.enabled) {
            settings.setEnabled(true);
            detailsOpen = true;
            return Action.OPEN_DETAILS;
        }
        settings.setEnabled(false);
        detailsOpen = false;
        return Action.TOGGLE_MASTER;
    }

    public Action onDetailClick() {
        detailsOpen = !detailsOpen;
        return detailsOpen ? Action.OPEN_DETAILS : Action.NONE;
    }

    public void closeDetails() {
        detailsOpen = false;
    }

    public boolean isDetailsOpen() {
        return detailsOpen;
    }
}
