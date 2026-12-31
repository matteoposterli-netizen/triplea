"""Games of 'ProPlus Prova Cloud': prova-cloud.json -> groups of seeds, and the games of a group."""

import glob
import json
import os
import subprocess
import sys


def gruppi(c):
    """One group of seeds a job; with "prove" (several tests in one run) in the tests' order."""
    n = c["per_job"]
    out = []
    for prova in c.get("prove", [c]):
        s = list(range(prova["semi"][0], prova["semi"][1] + 1))
        out += [" ".join(map(str, s[i : i + n])) for i in range(0, len(s), n)]
    print("gruppi=" + json.dumps(out))
    print("paralleli=" + str(c["paralleli"]))


def gioca(c, semi):
    worst = 0
    base = c
    for seme in semi.split():
        # the test of this seed: its name and levers over the common settings
        for prova in base.get("prove", []):
            if prova["semi"][0] <= int(seme) <= prova["semi"][1]:
                c = {**base, **prova}
        out = f"partite/{c['nome']}-seme{seme}"
        os.makedirs(out, exist_ok=True)
        args = [
            "kit/runner/bin/proplus-autoplay",
            "--mappa", "kit/ww2eur40_2nd_edition.xml",
            "--round", str(c["round"]),
            "--tipo", "Axis=europa1940,Allies=europa1940",
            "--rischio", "Axis=Equilibrato,Allies=Equilibrato",
            "--seme", seme,
            "--output", out,
            "--nome", f"{c['nome']} (seme {seme})",
            "--minuti", "110",
            "--tetto-strategia", "70",
            "--profilo-caselle", c.get("caselle", "Allies=si,Axis=no"),
        ]
        # the levers of "acceso" are added to the boxes; without it exactly the panel's game
        if c.get("acceso"):
            args += ["--stratega-acceso", c["acceso"]]
        if c["round"] >= 60:
            args += ["--fino-a-vittoria", "si"]
        with open(out + "/partita.log", "wb") as log:
            code = subprocess.run(args, stdout=log, stderr=subprocess.STDOUT).returncode
        subprocess.run(["gzip", "-f", out + "/partita.log"], check=False)
        for ombra in glob.glob(out + "/diario/*/*-ombra-R*.json"):
            os.remove(ombra)
        print(seme, "uscita", code, flush=True)
        worst = max(worst, code)
    sys.exit(worst)


if __name__ == "__main__":
    with open(sys.argv[2]) as f:
        conf = json.load(f)
    if sys.argv[1] == "gruppi":
        gruppi(conf)
    else:
        gioca(conf, sys.argv[3])
