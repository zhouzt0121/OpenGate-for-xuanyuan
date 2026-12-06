Default release includes UI icon licensing and the Clean Your TV motion reference license. OpenCV, NanoTrack and the C++ runtime below belong to the optional experiments build, retained in the source archive.

# Third-party components

OpenCV 4.13.0 is from the official Maven Central Android AAR. Only the needed Java packages and arm64 native libraries are included. OpenCV license: OpenCV-APACHE-2.0.txt. AAR provenance and SHA256 of included files are in ../dependencies.json.

NanoTrack is by Honglin Chu. Author project: https://github.com/HonglinChu/NanoTrack ; author training/model repository: https://github.com/HonglinChu/SiamTrackers/tree/master/NanoTrack . The author's project publishes Apache 2.0 licensing (NanoTrack-APACHE-2.0.txt) and includes converted versions of its tracking models. The ONNX v2 backbone and head used here are the author-provided files linked by OpenCV's TrackerNano documentation: https://docs.opencv.org/4.13.0/javadoc/org/opencv/video/TrackerNano.html . Exact file hashes and source are recorded in ../dependencies.json.

libc++_shared.so is the LLVM C++ runtime distributed with the official OpenCV Android AAR. LLVM license reference: https://github.com/llvm/llvm-project/blob/main/libcxx/LICENSE.TXT .

Inference is entirely local. The Android application does not request INTERNET permission, Google Play services or a remote model download.

UI icons use Google Material Symbols Rounded under Apache 2.0 (Material-Symbols-APACHE-2.0.txt). The rear-display module, DV letters and open/closed screen-lock outlines are custom vector artwork for this app.

MenuMotion uses a restrained spring response informed by Clean Your TV (Gathin, MIT), specifically launcher/app/src/main/java/com/gathin/tvhome/MainActivity.java and AppAdapter.java. Source: https://github.com/Gathin23/cleanyourtv . License: Clean-Your-TV-MIT.txt. No TV assets, Outfit font, or AndroidX dependency are copied.
