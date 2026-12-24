/** Counting votes. Nothing here knows about clubs or the network. */

/**
 * Ranked choice. A ballot is a list of names, the best first; it may leave some out. The lowest name goes out in each
 * round and its ballots move on, until one name has more than half of the ballots that still count.
 *
 * A tie for the last place goes to those that did worse in an earlier round, the latest one first. If that doesn't tell
 * them apart, all of them go out, unless nobody would be left: then there is no winner.
 */
export function ranked(names, ballots) {
  let left = [...names];
  const rounds = [];
  while (left.length) {
    const counts = Object.fromEntries(left.map((name) => [name, 0]));
    let valid = 0;
    for (const ballot of ballots) {
      const first = ballot.find((name) => name in counts);
      if (first === undefined) continue;
      counts[first]++;
      valid++;
    }
    const round = { counts, out: [] };
    rounds.push(round);
    if (!valid) return { winner: null, rounds };
    const best = left.find((name) => counts[name] * 2 > valid);
    if (best) return { winner: best, rounds };
    let last = lowest(left, counts);
    for (let i = rounds.length - 2; i >= 0 && last.length > 1; i--) last = lowest(last, rounds[i].counts);
    if (last.length === left.length) return { winner: null, rounds };
    round.out = last;
    left = left.filter((name) => !last.includes(name));
  }
  return { winner: null, rounds };
}

function lowest(names, counts) {
  const least = Math.min(...names.map((name) => counts[name]));
  return names.filter((name) => counts[name] === least);
}

/** For and against. More than half of the votes cast decide, so a tie fails. */
export function majority(votes) {
  const yes = votes.filter(Boolean).length;
  const no = votes.length - yes;
  return { yes, no, passed: yes > no };
}
