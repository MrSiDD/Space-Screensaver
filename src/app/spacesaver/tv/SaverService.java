package app.spacesaver.tv;

import android.service.dreams.DreamService;

/** NASA picture slideshow with a small caption and the time. */
public class SaverService extends DreamService {
    private SaverView view;

    @Override public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        view = new SaverView(this, new Deck(getCacheDir()));
        setContentView(view);
    }

    @Override public void onDreamingStarted() { super.onDreamingStarted(); if (view != null) view.begin(); }
    @Override public void onDreamingStopped() { super.onDreamingStopped(); if (view != null) view.end(); }
    @Override public void onDetachedFromWindow() { if (view != null) view.end(); super.onDetachedFromWindow(); }
}
