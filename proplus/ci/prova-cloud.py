"""Games of 'ProPlus Prova Cloud': prova-cloud.json -> groups of seeds, and the games of a group."""

import glob
import json
import os
import subprocess
import sys


def gruppi(c):
    s = list(range(c["semi"][0], c["semi"][1] + 1))
    n = c["per_job"]
    print("gruppi=" + json.dumps([" ".join(map(str, s[i : i + n])) for i in range(0, len(s), n)]))
    print("paralleli=" + str(c["paralleli"]))


def gioca(c, semi):
    worst = 0
    for seme in semi.split():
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
        # without "acceso" the game is exactly the one of the two boxes of the panel
        if c.get("acceso"):
            args += ["--stratega-acceso", c["acceso"], "--quota-veloce", "Axis=90"]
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
