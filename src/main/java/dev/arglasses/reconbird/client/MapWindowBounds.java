package dev.arglasses.reconbird.client;

/** 屏幕空间中地图和命令栏彼此独立，位置和尺寸持久化为相对于视口的比例。 */
record MapWindowBounds(int x, int y, int width, int height) {
    static MapWindowBounds fit(int w, int h, boolean immersive, double widthFactor, double heightFactor,
                               double offsetX, double offsetY) {
        int panel = Math.clamp(Math.round(w * .18f), 78, 150);
        int available = Math.max(25, w - panel - 12);
        int maximumHeight = Math.max(50,h-12);
        int pw = Math.clamp((int)Math.round(w * (immersive?.83:.69) * widthFactor),
                Math.min(106,available),available);
        int ph = Math.clamp((int)Math.round(h * (immersive?.95:.79) * heightFactor),
                Math.min(104,maximumHeight),maximumHeight);
        int x = 5 + Math.clamp((int)Math.round(offsetX*w),0,Math.max(0,available-pw));
        int y = 5 + Math.clamp((int)Math.round(offsetY*h),0,Math.max(0,maximumHeight-ph));
        return new MapWindowBounds(x,y,pw,ph);
    }

    int right() { return x + width; }
    int bottom() { return y + height; }
    int contentTop() { return y+23; }
    int contentBottom() { return Math.max(contentTop()+16,bottom()-25); }
    boolean contains(double mx,double my) { return mx>=x && mx<right() && my>=y && my<bottom(); }
    boolean content(double mx,double my) { return contains(mx,my) && my>=contentTop() && my<contentBottom(); }
    double cx() { return x + width*.5; }
    double cy() { return (contentTop()+contentBottom())*.5; }
}
