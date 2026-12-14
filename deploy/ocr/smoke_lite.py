"""Exercise a running lite service with synthetic data only (requires Pillow)."""
import io
import json
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from PIL import Image, ImageDraw, ImageFont


def extract(data, mode="contract"):
    request = Request(sys.argv[1] + "/extract", data, {
        "Content-Type": "application/octet-stream", "X-Document-Mode": mode})
    with urlopen(request, timeout=30) as response:
        body = json.load(response)
    assert body["parserVersion"] == "rapidocr-onnx-1.4.4"
    return body


def encode(image, fmt="PNG"):
    buf = io.BytesIO()
    image.save(buf, fmt)
    return buf.getvalue()


names = ["林小明", "李小红", "王建国"]


def check(index, mode="contract"):
    image = Image.new("RGB", (980, 1150), "white")
    font = ImageFont.truetype(sys.argv[2], 42)
    draw = ImageDraw.Draw(image)
    for i, text in enumerate(["劳动合同", "甲方：测试科技有限公司", "乙方：" + names[index],
                              "工作岗位：软件工程师", "月工资：8000元"]):
        draw.text((80, 80 + i * 135), text, "black", font)
    start = time.monotonic()
    parts = extract(encode(image, ["PNG", "JPEG", "WEBP"][index]), mode)["parts"]
    result = "".join(part["text"] for part in parts)
    assert "劳动合同" in result and names[index] in result
    assert not any(n in result for n in names if n != names[index])
    assert all(len(p["box"]) == 4 and 0 <= p["confidence"] <= 1 for p in parts)
    print(mode, index, round(time.monotonic() - start, 2), "s")


if __name__ == "__main__":
    with ThreadPoolExecutor(max_workers=3) as pool:
        list(pool.map(check, range(3)))
    check(0, "general")
    blank = extract(encode(Image.new("RGB", (4000, 5000), "white")))
    assert not blank["parts"] and blank["unverifiable"]
    try:
        extract(b"invalid")
    except HTTPError as exc:
        assert exc.code == 422
    else:
        raise AssertionError("invalid file accepted")
    print("smoke passed")
