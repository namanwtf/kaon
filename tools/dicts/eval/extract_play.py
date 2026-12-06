"""Turns the Project Gutenberg text of "The Importance of Being Earnest" (eBook #844, public domain) into the evaluation
text of the flick-up words: the spoken lines only (speaker names, stage directions and the Gutenberg header and licence
removed), one sentence per line, without the 2 sentences that use the word for charity work. Usage: python extract_play.py 844.txt flick_eval_play_en.txt (then put the comment
header of prediction/src/test/resources/flick_eval_play_en.txt back on top)."""
import re, sys
src, out = sys.argv[1], sys.argv[2]
text = open(src, encoding='ascii', errors='replace').read()
body = text.split('***START OF THE PROJECT GUTENBERG EBOOK')[1].split('***END OF THE PROJECT GUTENBERG EBOOK')[0]
body = body.split('\n', 1)[1]
# start at the first scene
i = body.find('FIRST ACT')
body = body[i:]
paras = re.split(r'\n\s*\n', body)
speech = []
for p in paras:
    p = ' '.join(p.split())
    m = re.match(r'^(Lady Bracknell|Miss Prism|[A-Z][a-z]+)\.\s+(.*)$', p)
    if not m:
        continue
    s = m.group(2)
    s = re.sub(r'\[[^\]]*\]', ' ', s)   # stage directions
    s = s.replace('_', '')
    s = ' '.join(s.split())
    if s:
        speech.append(s)
sents = []
for s in speech:
    for part in re.split(r'(?<!\bMr\.)(?<!\bMrs\.)(?<!\bDr\.)(?<=[.!?])\s+(?=[A-Z\'])', s):
        part = part.strip()
        # the project's word rules: a few sentences with words that may not appear in the repository are left out
        if re.search(r'[A-Za-z]', part) and 'philan' not in part.lower():
            sents.append(part)
with open(out, 'w') as f:
    for s in sents:
        f.write(s + '\n')
print(len(sents), sum(len(s.split()) for s in sents))
