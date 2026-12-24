package org.inaturalist.android;

import android.text.Spannable;
import android.text.style.ClickableSpan;
import android.widget.TextView;

import me.saket.bettermovementmethod.BetterLinkMovementMethod;

/**
 * Handles link taps in text views whose text can also be selected (android:textIsSelectable), such as comments.
 *
 * BetterLinkMovementMethod highlights a link while it's touched, by adding a span to the text. In a text view with a
 * wrap_content width that causes a new layout in the middle of the tap. If the text view is inside a ListView and has
 * the focus (i.e. it was tapped before), the ListView's layout cancels the tap, so the link never opens. That's why
 * links aren't highlighted here.
 */
public class SelectableLinkMovementMethod extends BetterLinkMovementMethod {
    @Override
    protected void highlightUrl(TextView textView, ClickableSpan clickableSpan, Spannable text) {
    }

    @Override
    protected void removeUrlHighlightColor(TextView textView) {
    }
}
