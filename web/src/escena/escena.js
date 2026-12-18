// Animación de portada "Pesca en el sur de Chile" (pesca-chilena-v7, aportada por el dueño).
// Solo mueve el SVG de la escena; no pide nada a la red. El día/noche sigue el tema de la web.
export function iniciarEscena({ esNoche, alCambiarTema }) {
const $=id=>document.getElementById(id), ns='http://www.w3.org/2000/svg';
const T=15, WATER=340, PI=Math.PI, TAU=2*PI;
const clamp=(v,a=0,b=1)=>Math.max(a,Math.min(b,v)), mix=(a,b,u)=>a+(b-a)*u, smooth=u=>{u=clamp(u);return u*u*(3-2*u)}, s=(t,a,b)=>smooth((t-a)/(b-a));
const n=v=>Number(v.toFixed(2)), point=(x,y)=>[x,y], lerp=(a,b,u)=>[mix(a[0],b[0],u),mix(a[1],b[1],u)], coords=p=>p.map(n).join(' '), polar=(p,a,l)=>[p[0]+Math.cos(a)*l,p[1]+Math.sin(a)*l];
const attr=(el,key,val)=>el.setAttribute(key,val), path=(id,d)=>attr($(id),'d',d), move=(id,x,y,a=0,scale=1)=>attr($(id),'transform',`translate(${n(x)} ${n(y)}) rotate(${n(a)}) scale(${n(scale)})`), alpha=(id,o)=>attr($(id),'opacity',n(clamp(o)));
const el=(tag,props,parent)=>{let e=document.createElementNS(ns,tag);for(let [k,v] of Object.entries(props))attr(e,k,v);parent.appendChild(e);return e};
let seed=873;const rand=()=>{seed=(seed*16807)%2147483647;return seed/2147483647};
for(let i=0;i<93;i++){let x=rand()*1200,y=307+rand()*17;el('use',{href:'#pine',transform:`translate(${n(x)} ${n(y)}) scale(${n(.10+rand()*.16)})`,opacity:n(.45+rand()*.55)},$('forest'))}
for(let i=0;i<36;i++){let x=rand()*1200,y=rand()*165;el('circle',{cx:n(x),cy:n(y),r:n(.6+rand()*1.1),opacity:n(.35+rand()*.6)},$('stars'))}
for(let i=0;i<47;i++){let x=17+rand()*76,y=-18+rand()*26;el('circle',{cx:n(x),cy:n(y),r:n(.55+rand()*1.25),opacity:n(.45+rand()*.55)},$('fishSpots'))}
const waveNodes=[],trailNodes=[],rippleNodes=[],dropNodes=[];
for(let i=0;i<39;i++){let y=350+rand()*280,x=rand()*1200,w=16+rand()*84;waveNodes.push({node:el('path',{'stroke-width':n(.7+rand()*1.1),opacity:n(.09+rand()*.32)},$('waves')),x,y,w,p:rand()*TAU})}
for(let i=0;i<17;i++){let y=350+i*8,w=10+i*3+rand()*14;trailNodes.push({node:el('path',{'stroke-width':n(2+rand()*2),opacity:n(.15+rand()*.55)},$('sunTrail')),y,w,p:rand()*TAU})}
for(let i=0;i<9;i++)rippleNodes.push(el('ellipse',{rx:1,ry:1,opacity:0},$('ripples')));
for(let i=0;i<20;i++)dropNodes.push(el('ellipse',{rx:2,ry:3,opacity:0},$('drops')));
const guideNodes=[...$('guides').children];
function cubic(a,b,c,d,u){let v=1-u;return [v*v*v*a[0]+3*v*v*u*b[0]+3*v*u*u*c[0]+u*u*u*d[0],v*v*v*a[1]+3*v*v*u*b[1]+3*v*u*u*c[1]+u*u*u*d[1]]}
function segments(t,frames){for(let i=1;i<frames.length;i++)if(t<=frames[i][0])return mix(frames[i-1][1],frames[i][1],s(t,frames[i-1][0],frames[i][0]));return frames.at(-1)[1]}
function positions(t,frames){for(let i=1;i<frames.length;i++)if(t<=frames[i][0])return lerp(frames[i-1][1],frames[i][1],s(t,frames[i-1][0],frames[i][0]));return frames.at(-1)[1]}
function splash(t,start,x,force=1,slot=0){
 for(let i=0;i<3;i++){let a=(t-start-i*.16)/1.18,node=rippleNodes[slot*3+i];if(a<0||a>1)continue;attr(node,'cx',x);attr(node,'cy',WATER+2);attr(node,'rx',n(6+a*68*force));attr(node,'ry',n(2+a*12*force));attr(node,'opacity',n((1-a)*.8))}
 for(let i=0;i<6;i++){let a=(t-start)/.65,node=dropNodes[slot*6+i];if(a<0||a>1)continue;let dx=(i-2.5)*22*force, h=(28+12*Math.sin(i*3.1))*force;attr(node,'cx',n(x+dx*a));attr(node,'cy',n(WATER-4*h*a*(1-a)));attr(node,'rx',n(1.2+force*.8));attr(node,'ry',n(2.5+force));attr(node,'opacity',n(1-a))}
}
function frame(t){
 t=((t%T)+T)%T;
 const cycle=TAU*t/T;
 // Pose, flexión y movimiento corporal proceden del mismo reloj.
 let angle=segments(t,[[0,-48],[.72,-144],[1.02,-76],[1.4,-22],[2.07,-13],[5.8,-19],[6.24,-20],[6.54,-68],[7.25,-38],[8.1,-72],[8.75,-33],[9.3,-64],[10.05,-52],[11.1,-66],[12.2,-66],[13.1,-26],[14.15,-48],[15,-48]]);
 let fight=s(t,6.24,6.5)*(1-s(t,9.65,10.28));
 let tension=s(t,6.25,6.48)*(1-s(t,11.9,12.65));
 let flex=5+37*s(t,.57,.94)*(1-s(t,.94,1.57))+67*fight+20*tension*(1-fight);
 flex+=fight*9*Math.sin(t*18);
 angle+=fight*4*Math.sin(t*13);
 const back=s(t,6.25,6.72)*(1-s(t,10.5,11.35)), cast=s(t,.05,.75)*(1-s(t,.75,1.46));
 let rootX=211-23*back+3*Math.sin(cycle), rootY=369+2*cast+2*fight*Math.sin(t*9);
 move('fisher',rootX,rootY);
 let step=s(t,6.35,6.8)*(1-s(t,10.55,11.55)), stride=step*18;
 let lift=step>0&&step<1?Math.sin(step*PI)*9:0;
 path('legBack',`M-14 -53 Q${n(-23-stride*.28)} -28 ${n(-24-stride)} ${n(-10-lift)}`);
 path('legFront',`M16 -52 Q${n(21+stride*.22)} -29 19 -10`);
 path('bootBack',`M${n(-24-stride)} ${n(-16-lift)} L${n(-25-stride)} ${n(-3-lift)} L${n(-12-stride)} ${n(-3-lift)}`);
 path('bootFront','M19 -17 L19 -3 L34 -3');
 path('soleBack',`M${n(-30-stride)} ${n(4-lift)} h23`);path('soleFront','M12 5h28');
 let lean=cast*-11+back*-12+fight*3*Math.sin(t*9)+s(t,10,10.8)*3*(1-s(t,12.2,13));
 attr($('torso'),'transform',`rotate(${n(lean)} 0 -50)`);
 const rot=lean*PI/180, body=p=>{let x=p[0],y=p[1]+50;return [x*Math.cos(rot)-y*Math.sin(rot),y*Math.cos(rot)+x*Math.sin(rot)-50]};
 const rad=angle*PI/180, shoulder=body([13,-101]), rearShoulder=body([-14,-102]);
 let hand=body([30+15*Math.cos(rad),-83+18*Math.sin(rad)]);
 const elbow=lerp(shoulder,hand,.52);elbow[1]+=19;
 const armD=`M${coords(shoulder)} Q${coords(elbow)} ${coords(hand)}`;
 path('frontSleeve',armD);path('frontSleeveLight',armD);
 attr($('frontHand'),'cx',n(hand[0]));attr($('frontHand'),'cy',n(hand[1]));
 const base=[rootX+hand[0],rootY+hand[1]], butt=polar(base,rad,-22);
 const rodB=polar(base,rad,63),rodC=polar(polar(base,rad,127),rad+PI/2,flex*.24),tip=polar(polar(base,rad,166),rad+PI/2,flex);
 const rodD=`M${coords(base)} C${coords(rodB)} ${coords(rodC)} ${coords(tip)}`;
 path('rod',rodD);path('rodHighlight',rodD);path('grip',`M${coords(butt)} L${coords(polar(base,rad,14))}`);
 let reel=polar(base,rad,-5);move('reel',reel[0],reel[1],angle+25);
 let wind=clamp((t-2.2)/4)*4.2+clamp((t-6.5)/4)*5.8;
 attr($('crank'),'transform',`rotate(${n(wind*360)} 0 13)`);
 for(let i=0;i<3;i++){let q=cubic(base,rodB,rodC,tip,[.36,.68,1][i]);attr(guideNodes[i],'cx',n(q[0]));attr(guideNodes[i],'cy',n(q[1]))}
 // Cada objeto se ancla a la boca del pez o al ojal de la cucharilla.
 let lure, fish=[1115,505], fishRot=0, fishScale=.75, fishVis=0, lureVis=1, end, arc=22;
 if(t<.88){lure=positions(t,[[0,[399,340]],[.4,[313,227]],[.88,[116,148]]]);arc=-15}
 else if(t<2.05){let q=clamp((t-.88)/1.17);lure=[mix(116,1016,q),mix(148,WATER,q)-4*117*q*(1-q)];arc=mix(-15,20,q)-110*Math.sin(PI*q)}
 else if(t<6.25){let q=clamp((t-2.05)/4.2);lure=[mix(1016,638,smooth(q)),WATER+mix(0,91,s(q,0,.55))+10*Math.sin(TAU*q*4)*Math.sin(PI*q)];arc=mix(20,44,s(q,0,.12))+20*Math.sin(PI*q)}
 else {lure=positions(t,[[6.25,[638,431]],[6.45,[650,437]],[7.1,[779,478]],[7.75,[705,432]],[8.42,[787,282]],[8.86,[750,430]],[9.4,[600,462]],[10.12,[425,361]],[10.75,[283,270]],[11.4,[267,251]],[12.05,[267,251]],[12.74,[430,340]],[13.35,[431,396]],[14.35,[399,340]],[15,[399,340]]]);}
 if(t>=3.1&&t<6.25){
  let q=s(t,3.1,6.25), pause=10*Math.sin(t*8)*Math.sin(PI*q);fish=[lure[0]+mix(120,0,q)+pause,lure[1]+mix(64,0,q)+9*Math.sin(t*4)*Math.sin(PI*q)];
  fishVis=s(t,3.1,4.3)*.82;fishScale=mix(.62,.76,q);fishRot=7*Math.sin(t*5);
 }else if(t>=6.25&&t<12.3){
  fish=lure.slice();fishVis=mix(.82,1,s(t,6.25,6.6));fishScale=mix(.76,.89,s(t,6.25,11));
  fishRot=segments(t,[[6.25,0],[7.05,19],[7.7,-20],[8.05,34],[8.42,-42],[8.86,16],[9.4,-5],[10.1,35],[10.85,83],[12.3,83]]);
  fishRot+=fight*8*Math.sin(t*16);
  lureVis=1-s(t,6.25,6.4);
 }else if(t>=12.3){
  fish=positions(t,[[12.3,[315.6878,277.5841]],[12.83,[449,350]],[13.45,[567,418]],[14.5,[820,498]],[15,[950,535]]]);fishRot=segments(t,[[12.3,83],[12.83,156],[13.2,164],[15,171]]);fishVis=1-s(t,13.05,14.6);
  fishScale=mix(.89,.6,s(t,12.3,15));lureVis=s(t,12.3,13.1);
 }
 // La boca es el origen local del pez, de modo que el extremo de la línea no deriva.
 end=t>=6.25&&t<12.3?fish:lure;
 if(t>=6.25&&t<12.3)arc=mix(44,3,tension);
 let hang=(t<6.25||t>=12.3)?arc:Math.max(2,arc);
 let control1=lerp(tip,end,.33),control2=lerp(tip,end,.68);
 control1[1]+=hang;control2[1]+=hang;
 path('line',`M${coords(tip)} C${coords(control1)} ${coords(control2)} ${coords(end)}`);
 move('fish',fish[0],fish[1],fishRot,fishScale);if(t>=12.3){attr($('fish'),'transform',`translate(${n(fish[0])} ${n(fish[1])}) rotate(${n(fishRot)}) scale(${n(fishScale)} ${n(fishScale*(1-2*s(t,12.3,12.65)))})`)}alpha('fish',fishVis);
 attr($('fishTail'),'transform',`rotate(${n(8*Math.sin(t*(fight>0.1?32:16)))} 94 0)`);
 const lureAngle=Math.atan2(control2[1]-end[1],control2[0]-end[0])*180/PI;attr($('lure'),'transform',`translate(${n(end[0])} ${n(end[1])}) rotate(${n(lureAngle+12*Math.sin(t*16))}) scale(.83 -.83)`);alpha('lure',lureVis);
 // Mano libre sigue la manivela durante la recogida y sostiene la trucha al levantarla.
 let ca=wind*TAU, ra=(angle+25)*PI/180;
 let hx=8*Math.cos(ca)-4*Math.sin(ca),hy=13+8*Math.sin(ca)+4*Math.cos(ca);
 let rh=[reel[0]-rootX+hx*Math.cos(ra)-hy*Math.sin(ra),reel[1]-rootY+hx*Math.sin(ra)+hy*Math.cos(ra)];
 let reach=s(t,10.2,11.1)*(1-s(t,12.02,12.6));
 let target=lerp(rh,[fish[0]-rootX+3,fish[1]-rootY+25],reach);
 // Longitud limitada para mantener el brazo anatómicamente próximo al cuerpo.
 let delta=[target[0]-rearShoulder[0],target[1]-rearShoulder[1]],dist=Math.hypot(...delta);
 if(dist>54)target=[rearShoulder[0]+delta[0]*54/dist,rearShoulder[1]+delta[1]*54/dist];
 let re=lerp(rearShoulder,target,.5);re[1]+=21;
 let rearD=`M${coords(rearShoulder)} Q${coords(re)} ${coords(target)}`;
 path('backSleeve',rearD);path('backSleeveLight',rearD);attr($('backHand'),'cx',n(target[0]));attr($('backHand'),'cy',n(target[1]));
 const smiling=s(t,10.3,10.9)*(1-s(t,12.2,13));path('mouth',smiling>.5?'M16 -137 Q23 -128 27 -137':'M17 -135 Q23 -134 26 -136');
 let blink=[3.13,7.2,11.8,14.15].some(v=>Math.abs(t-v)<.09);path('eye',blink?'M19 -151q3 2 6 0':'M22 -152v2');
 attr($('hat'),'transform',`rotate(${n(1.5*Math.sin(cycle*5))} 0 -163)`);attr($('beard'),'transform',`rotate(${n(1.5*Math.sin(cycle*7))} 0 -140)`);
 move('reaction',rootX+22,rootY-213,0,.85+.15*Math.sin(t*17));alpha('reaction',s(t,6.25,6.42)*(1-s(t,6.85,7.22)));
 move('sparkle',fish[0]+12,fish[1]+20,0,1+.17*Math.sin(t*12));alpha('sparkle',s(t,10.45,10.85)*(1-s(t,11.8,12.15)));
 for(let node of [...rippleNodes,...dropNodes])attr(node,'opacity',0);
 splash(t,2.05,1016,1,0);splash(t,8.08,761,.85,1);splash(t,8.63,763,1.2,0);splash(t,12.79,449,.8,2);
 // Movimiento ambiental periódico: no se reinicia visiblemente al cerrar el ciclo.
 move('cloud1',19*Math.sin(cycle),0);move('cloud2',-24*Math.sin(cycle),0);move('cloud3',15*Math.sin(cycle+.8),0);
 move('deepFish',25*Math.sin(cycle+.8),4*Math.sin(cycle*2));
 for(let {node,x,y,w,p} of waveNodes){let xx=x+12*Math.sin(cycle+p);attr(node,'d',`M${n(xx)} ${n(y)} q${n(w*.5)} ${n(1.5*Math.sin(cycle*2+p))} ${n(w)} 0`)}
 for(let {node,y,w,p} of trailNodes){let x=978-w*.5+10*Math.sin(cycle*2+p);attr(node,'d',`M${n(x)} ${y} h${n(w*(1+.16*Math.sin(cycle*3+p)))}`)}
}

const route=$('routeV2'), routeLength=route.getTotalLength();
for(let i=0;i<110;i++){let x=rand()*1200,y=rand()*650;if(x>680&&y>0)continue;let g=el('g',{transform:`translate(${n(x)} ${n(y)})`},$('travelTrees'));el('ellipse',{cx:4,cy:6,rx:15,ry:10,fill:'#678b73',opacity:.28},g);el('circle',{r:8+rand()*10,fill:i%2?'#648d77':'#789d80'},g);}
const captions=[[0,1.5,'Planifica tus salidas de pesca.'],[1.5,3.5,'Spots públicos o privados. Tú eliges.'],[3.5,7,'Traza tu ruta al destino.'],[7,18.3,'Vive la pasión por la pesca.'],[18.3,20.4,'Registra tus capturas por spot.'],[20.4,23,'Comparte tu pasión con amigos.'],[23,25.8,'Tus amigos pueden reaccionar y comentar.'],[25.8,29,'Cuida lo que amas.']];
const caption=$('storyCaption'), captionButton=$('captionButton');
captionButton.addEventListener('click',()=>{caption.hidden=!caption.hidden;captionButton.setAttribute('aria-pressed',String(!caption.hidden));});
function showCaption(t){const c=captions.find(([a,b])=>t>=a&&t<b);if(!c){caption.style.opacity=0;return;}if(caption.textContent!==c[2])caption.textContent=c[2];caption.style.opacity=String(Math.min(1,(t-c[0])/.3,(c[1]-t)/.3));}
function story(t){
 // Redistribución V7: planificación 4.67 s, viaje 2.33 s; desde 7 s todo intacto.
 const planEnd=14/3;
 if(t<7)t=t<planEnd?t*0.75:3.5+(t-planEnd)*1.5;
 // Medio segundo adicional en cada pantalla social, sin alterar las otras escenas.
 t=t<22? t : t<22.5?22 : t<25.5?t-.5 : t<26?25:t-1;
 let f=t<7?0:t<18.3?t-7:t<23?11.3:t<25.5?11.3:Math.min(14.99,11.3+(t-25.5)*1.48);
 showCaption(t);
 frame(f);
 const fade=(a,b)=>s(t,a,a+.55)*(1-s(t,b-.55,b));
 alpha('homeV2',t<3.6?1-s(t,3.1,3.6):s(t,28.2,29));
 alpha('travelV2',fade(3.1,7.4));
 alpha('captureV2',fade(18.1,23.1));alpha('friendV2',fade(22.7,25.9));
 alpha('planBubble',1-s(t,1.4,2.1));alpha('mapPhone',s(t,.35,1.1));alpha('goSpot',s(t,1.6,2.1));
 alpha('spotTap',s(t,1.1,1.4)*(1-s(t,2.4,2.8)));move('steamV2',0,-4*Math.sin(t*2));
 let q=s(t,3.3,6.9),p=route.getPointAtLength(q*routeLength),p2=route.getPointAtLength(Math.min(routeLength,q*routeLength+2)),p0=route.getPointAtLength(Math.max(0,q*routeLength-2));move('carV2',p.x,p.y,Math.atan2(p2.y-p0.y,p2.x-p0.x)*180/PI);
 alpha('capturePhone',s(t,18.65,19.3));alpha('joeMobile',s(t,18.1,18.5));alpha('flashV2',s(t,18.5,18.59)*(1-s(t,18.59,18.85))*.85);
 alpha('contactV2',s(t,20.2,20.65));alpha('sentV2',s(t,21.5,21.85));
 attr($('heartV2'),'fill',t>24.05?'#c96e77':'#edf2f5');alpha('commentV2',s(t,24.2,24.7));
}

const reduced=matchMedia('(prefers-reduced-motion: reduce)'), hero=$('pescaHero'), pauseBtn=$('pauseButton');
let night=false,paused=false,raf=0,elapsed=0,last=null;
function theme(){hero.classList.toggle('night',night)}
night=esNoche();theme();const dejarTema=alCambiarTema(()=>{night=esNoche();theme()});
function tick(ms){if(last!==null)elapsed=(elapsed+Math.min((ms-last)/1000,.10))%30;last=ms;story(elapsed);raf=requestAnimationFrame(tick)}
function update(){cancelAnimationFrame(raf);last=null;pauseBtn.hidden=reduced.matches;if(reduced.matches){showCaption(10);frame(4.9);for(const id of ['homeV2','travelV2','captureV2','friendV2'])alpha(id,0);return}if(!paused&&!document.hidden)raf=requestAnimationFrame(tick)}
pauseBtn.addEventListener('click',()=>{paused=!paused;pauseBtn.setAttribute('aria-pressed',String(paused));pauseBtn.setAttribute('aria-label',paused?'Reproducir animación':'Pausar animación');path('pauseIcon',paused?'M8 5l11 7-11 7Z':'M9 5v14M15 5v14');update()});
reduced.addEventListener('change',update);document.addEventListener('visibilitychange',update);
if(reduced.matches)frame(4.9);else story(0);update();
return ()=>{cancelAnimationFrame(raf);reduced.removeEventListener('change',update);document.removeEventListener('visibilitychange',update);dejarTema()};
}
