package io.github.marhotiewer;

import io.github.marhotiewer.gui.App;

import java.awt.GraphicsEnvironment;

/** Starts RankedMapFinder, a desktop app: double-click the jar, or run {@code java -jar RankedMapFinder.jar}. */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("RankedMapFinder is a desktop app and needs a screen to show its window.");
            System.exit(1);
        }
        App.open(); // the app exits when its window is closed
    }
}
