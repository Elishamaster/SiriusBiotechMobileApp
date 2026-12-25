"""Conservative US keyboard to Russian layout recovery for profile text."""
import re

_KEYS = str.maketrans("`qwertyuiop[]asdfghjkl;'zxcvbnm,.",
                     "ёйцукенгшщзхъфывапролджэячсмитьбю")
_CUES = {"хочу", "люблю", "обожаю", "знаю", "нравится", "интересуюсь", "занимаюсь",
         "увлекаюсь", "умею", "изучаю", "играю", "привет", "программирую", "хобби",
         "рисовать", "играть", "петь", "научиться", "изучить", "читать", "писать"}
_TYPED = {"python", "java", "javascript", "sql", "c++", "c#", "c", "r", "rust", "go",
          "swift", "kotlin", "typescript", "linux", "minecraft", "html", "css", "php"}


def prepare_text(text):
    text = text.strip().rstrip("\\").rstrip()
    if not any(ch.isalpha() for ch in text):
        return ""
    if re.search("[а-яё]", text, re.I):
        return text
    words = text.split()
    decoded = [w.lower().translate(_KEYS) for w in words]
    if not any(w.strip("!?") in _CUES for w in decoded):
        return text
    return " ".join(w if w.lower() in _TYPED else ru for w, ru in zip(words, decoded))
