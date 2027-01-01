"""Exhaust all decision combinations for the declarative Baiyu cases, with meetings
fulfilled. The multiplayer GameTests separately exercise proximity, timing and NBT.
Run from any directory with Python 3.9+.
"""
import json
from pathlib import Path


DATA = Path(__file__).resolve().parents[1] / 'src/main/resources/data/appletrain/story'
BOOK = json.loads((DATA / 'baiyu.json').read_text(encoding='utf-8'))
SCRIPTS = json.loads((DATA / 'episodes.json').read_text(encoding='utf-8'))


def check_scene(code, steps, chapter, scene):
    """Include variants where a four-seat case loses a spare player (35/38/39 players)."""
    cards = [c for c in chapter['cards'] if c['scene'] == scene]
    roles = {c['id'] for c in cards}
    assert roles == {s['actor'] for s in steps}
    omitted = [None]
    if len(cards) == 4:
        spare = next((c['id'] for c in cards if not any(p['target'] == c['id'] for p in cards)), None)
        if spare is not None:
            omitted.append(spare)
    reachable = set()
    all_options = {(s['id'], index) for s in steps for index in range(1, len(s['choices'])+1)}
    votes = [1, 2] if any(s.get('poll') for s in steps) else [0]
    optional = any('witness' in option['when'] for s in steps for option in s['choices'])
    total = 0

    def visit(i, answers, skip):
        if i == len(steps):
            return 1
        step = steps[i]
        if step['actor'] == skip:
            return visit(i+1, answers, skip)
        paths = 0
        for index, option in enumerate(step['choices'], 1):
            if all(answers.get(key) == value for key, value in option['when'].items()):
                reachable.add((step['id'], index))
                answers[step['id']] = index
                paths += visit(i+1, answers, skip)
                del answers[step['id']]
        assert paths, (code, skip, step['id'], answers)
        return paths

    for skip in omitted:
        met = set()
        for step in steps:
            if step['actor'] != skip:
                for peer in step['meet']:
                    if peer != skip:
                        met.update((step['actor'],peer))
        assert met == roles - {skip}, (code, skip, met)
        for vote in votes:
            for witness in ([0, 1] if optional else [1]):
                total += visit(0, {'poll': vote, 'witness': witness}, skip)
    assert reachable == all_options, (code, all_options - reachable)
    return total, len(reachable), len(roles)


if __name__ == '__main__':
    totals = [check_scene(f"{ch['code']}{n:02}", SCRIPTS[f"{ch['code']}{n:02}"], ch, n)
              for ch in BOOK['chapters'] for n in range(1,13) if not (ch['code']=='A' and n==1)]
    paths, options, jobs = map(sum, zip(*totals))
    assert jobs == 116 and len(totals) == 35
    print(f"{jobs} occupations, {len(totals)} cases, {options} reachable options, {paths} paths")
