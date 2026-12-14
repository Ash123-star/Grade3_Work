"""Contract-specific offline layout processing. A call owns exactly one image."""
import cv2
import numpy as np
from lxml import html
from PIL import ImageOps
from paddleocr import PPStructureV3


def engine():
    return PPStructureV3(
        cpu_threads=2,
        text_detection_model_name="PP-OCRv4_mobile_det",
        text_recognition_model_name="PP-OCRv4_mobile_rec",
        use_doc_orientation_classify=True, use_textline_orientation=True,
        use_doc_unwarping=True, use_table_recognition=True,
        use_formula_recognition=False, use_chart_recognition=False,
        use_seal_recognition=False)


def prepare(image):
    photo = ImageOps.exif_transpose(image).convert("L")
    photo.thumbnail((2600, 2600))
    gray = cv2.createCLAHE(clipLimit=1.8, tileGridSize=(12, 12)).apply(np.asarray(photo))
    h, w = gray.shape
    lines = cv2.HoughLinesP(cv2.Canny(gray, 60, 160), 1, np.pi / 360,
                            60, minLineLength=max(40, w // 6), maxLineGap=16)
    if lines is not None:
        angles = [np.degrees(np.arctan2(y2-y, x2-x)) for x, y, x2, y2 in lines[:, 0]]
        near_horizontal = [a for a in angles if abs(a) < 12]
        if len(near_horizontal) >= 3:
            angle = float(np.median(near_horizontal))
            transform = cv2.getRotationMatrix2D((w/2, h/2), angle, 1)
            gray = cv2.warpAffine(gray, transform, (w, h), borderValue=255)
    return cv2.cvtColor(gray, cv2.COLOR_GRAY2BGR)


def layout(result):
    ocr = result["overall_ocr_res"]
    lines = list(zip(ocr["rec_boxes"], ocr["rec_texts"], ocr["rec_scores"]))
    used = set()

    def part(text, box, score):
        return dict(text=text, box=list(map(int, box)), confidence=float(score),
                    locator="图片第1页", unverifiable=bool(score < .92))

    for block in result["parsing_res_list"]:
        left, top, right, bottom = block.bbox
        group = [i for i, (box, _, _) in enumerate(lines) if i not in used
                 and left <= (box[0]+box[2])/2 <= right and top <= (box[1]+box[3])/2 <= bottom]
        if block.label == "table" and block.content:
            rows = html.fromstring(block.content).xpath(".//tr")
            if rows:
                for row in rows:
                    cells = [cell.text_content().strip() for cell in row.xpath("./td|./th")]
                    if any(cells):
                        yield part(": ".join(cells), block.bbox,
                                   min((lines[i][2] for i in group), default=0))
                used.update(group)
                continue
        for i in group:
            box, text, score = lines[i]
            yield part(text, box, score)
        used.update(group)
    for i, (box, text, score) in enumerate(lines):
        if i not in used:
            yield part(text, box, score)
