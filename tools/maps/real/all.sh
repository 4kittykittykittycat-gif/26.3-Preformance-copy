cd /home/claude/ch1/realbake
one(){ m=$1; mkdir -p $m; python3 prep.py $m $2 $3 $4 $5 $m && python3 cams.py $m $m; cd $m; read W D Y N <<< $(python3 -c "import pickle;m=pickle.load(open('meta.pkl','rb'));print(m[1],m[2],m[3],len(m[0]))"); time ../bake w.bin $W $D $Y $N $6 $7; cd ..; }
one prison 304 96 1408 1296 700 600000
one council 0 0 1024 960 900 1000000
one city 992 1232 2032 2560 1000 1600000
bash fin.sh prison council city
