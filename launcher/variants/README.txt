Variant "lining": animated app-colour outline that grows to 4dp on focus (RingView), faint neutral shadow, detail card code dormant.
Archived 2026-12-02 before reverting to the plain lift+sheen focus. To bring it back: set LINING = true in MainActivity.java (flag near the top of the class),
or copy MainActivity.variant-lining.java over src\com\mihir\tvhome\MainActivity.java (that file also has the focus log and card code as of that moment).
Known issue with this variant: light tiles (YouTube, Prime) show white at the outline edge; a dark inner gap fixed that but the user disliked the gap.
