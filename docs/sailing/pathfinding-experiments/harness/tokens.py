import subprocess,sys,re
# Approximate tokens of the code I added: added lines in the diff vs a base commit (chars / 3.5)
base=sys.argv[1]; paths=sys.argv[2:]
diff=subprocess.run(['git','diff',base,'--']+paths,capture_output=True,text=True).stdout
untracked=subprocess.run(['git','ls-files','--others','--exclude-standard','--']+paths,capture_output=True,text=True).stdout.split()
added=[l[1:] for l in diff.splitlines() if l.startswith('+') and not l.startswith('+++')]
removed=[l[1:] for l in diff.splitlines() if l.startswith('-') and not l.startswith('---')]
for f in untracked: added+=open(f).read().splitlines()
def stats(lines):
    code=[l for l in lines if l.strip() and not l.strip().startswith(('*','/*','//'))]
    c=sum(len(l) for l in lines); return len(lines), len(code), c, round(c/3.5)
a=stats(added); r=stats(removed)
print(f"added: {a[0]} lines ({a[1]} code), {a[2]} chars, ~{a[3]} tokens; removed: {r[0]} lines, ~{r[3]} tokens; net ~{a[3]-r[3]} tokens")
