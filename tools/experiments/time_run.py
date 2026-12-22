import subprocess,time,resource,sys
t=time.monotonic();p=subprocess.run(sys.argv[1:]);print(f'MAX_RSS_KIB={resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss} total_s={time.monotonic()-t:.3f}',flush=True);sys.exit(p.returncode)
