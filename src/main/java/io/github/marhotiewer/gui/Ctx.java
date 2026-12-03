package io.github.marhotiewer.gui;

/** What every page needs: the app state and the services around it. */
record Ctx(AppState state, Settings settings, Controller controller, CoverCache covers, Previews previews, ActivityLog log, MainFrame frame) {
}
