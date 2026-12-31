ضع ملف النموذج MobileFaceNet.tflite في هذا المجلد (assets) بالاسم الدقيق:
MobileFaceNet.tflite

المواصفات المطلوبة للنموذج:
- Input tensor: [1, 112, 112, 3] FLOAT32 (RGB normalized: (pixel - 127.5) / 128.0)
- Output tensor: [1, 192] FLOAT32 (192-dimensional face embedding)
