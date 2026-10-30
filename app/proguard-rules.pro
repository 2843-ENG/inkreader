# JS 桥：@JavascriptInterface 依赖反射调用，方法名不能混淆
-keepclassmembers class com.inkreader.app.reader.ReaderActivity$JsBridge {
    public *;
}
-keepattributes JavascriptInterface
