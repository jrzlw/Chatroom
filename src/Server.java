import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;


public class Server extends JFrame implements KeyListener, ActionListener, ChatHub {
    SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    private Vector<Message> History=new Vector<Message>();
    private Vector< Vector<Integer> > Receiver=new Vector<Vector<Integer>>();
//    private Vector<ClientHandler> Users=new Vector<ClientHandler>();
    private boolean[] used=new boolean[100000];
    private String[] names=new String[100000];
    private Date[] logoutTime=new Date[100000];
    ConcurrentHashMap<Integer,ClientHandler> Users=new ConcurrentHashMap<Integer, ClientHandler>();
    public static void main(String args[]) throws IOException{new Server();}
    public void keyTyped(KeyEvent e){}
    public void keyReleased(KeyEvent e){}
    private JTextArea textArea;
    private JFrame frame;
    private JPanel panel;
    private JScrollPane scrollPane;
    private JButton button;
    private JTextField textField;
    private JButton switchButton;
    private boolean EnterToSend=false;
    private JTextField SendAnnounce;
    private boolean loop=true;
    HistoryDB historyDB;//SQLite storage for messages, receivers and users
    WebServer webServer;//browser client: static page, JSON API and SSE stream
    //numbers currently logged in; shared by the TCP and the browser login paths
    private final Set<Integer> activeIds=ConcurrentHashMap.newKeySet();
    public Server() throws IOException
    {
        textArea = new JTextArea();
        textArea.setEditable(false);
        textArea.setFont(new Font("Terminal", Font.PLAIN, 16));
        scrollPane = new JScrollPane(textArea);
        panel = new JPanel();
        textField = new JTextField(20);
        SendAnnounce = new JTextField(20);
        SendAnnounce.setEditable(false);
        SendAnnounce.setText("Press [Enter] to Send");
        button= new JButton("Send");
        switchButton = new JButton("↹");
        panel.add(SendAnnounce);
        panel.add(textField);
        panel.add(button);
        panel.add(switchButton);
        EnterToSend=true;
        this.add(scrollPane, BorderLayout.CENTER);
        this.add(panel, BorderLayout.SOUTH);
        this.setTitle("ChatRoom Server");
        this.setSize(800,500);
        this.setLocation(500,500);
        this.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        this.addWindowListener(new WindowAdapter()
        {
            public void windowClosing(WindowEvent e)
            {
                if(webServer!=null)webServer.stop();
                if(historyDB!=null)historyDB.close();
            }
        });
        this.setVisible(true);
        button.addActionListener(this);
        textField.addKeyListener(this);
        switchButton.addActionListener(this);
        //Setting UI, and add Listeners
        try
        {

            ServerSocket serverSocket =new ServerSocket(1009);
            textArea.append("Server Start\n");
            //open the SQLite history database next to this JAR (or next to the class files)
            File location = new File(Server.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File dataDirectory = location.isFile() ? location.getParentFile() : new File(".");
            historyDB=new HistoryDB(new File(dataDirectory, HistoryDB.DEFAULT_FILE_NAME));
            historyDB.open();
            //one-time import of the old plain text history, so existing records are kept
            int imported=historyDB.importLegacyTxt(new File(dataDirectory, HistoryDB.LEGACY_FILE_NAME));
            if(imported>0)textArea.append("Imported "+imported+" message(s) from "+HistoryDB.LEGACY_FILE_NAME+"\n");
            //load previous messages, their receivers and the known users
            for(HistoryDB.StoredMessage stored:historyDB.loadAll())
            {
                History.add(stored.message());
                Receiver.add(new Vector<Integer>(stored.receiverIds()));
                printMessage(stored.message());
            }
            for(HistoryDB.UserRecord user:historyDB.loadUsers())
            {
                if(user.userId()<0||user.userId()>=names.length)continue;
                names[user.userId()]=user.userName();
                logoutTime[user.userId()]=user.logoutTime();
                //never hand a stored number to a new user, otherwise "#number" would be ambiguous
                used[user.userId()]=true;
            }
            textArea.append("History database: "+historyDB.getFile().getPath()+"\n");
            //start the browser client; it uses the same history and the same users
            int webPort=Integer.getInteger("chatroom.web.port",8080);
            try
            {
                webServer=new WebServer(this,webPort,line->textArea.append(line+"\n"));
                webServer.start();
                textArea.append("Web client: http://localhost:"+webServer.getPort()+"/\n");
            }
            catch(Exception e)
            {
                textArea.append("Web client failed to start: "+e+"\n");
                webServer=null;
            }
            //continue to wait for client's connection
            while (true) {
                Socket clientSocket = serverSocket.accept();
                ClientHandler qwq = new ClientHandler(clientSocket);
                (new Thread(qwq)).start();//Users.add(qwq);
            }
        }catch(Exception e)
        {
            textArea.append("Server startup failed: " + e + "\n");
            e.printStackTrace();
        }
    }
    //send a message or command from input space
    public void sendMessage()
    {
        JScrollBar verticalScrollBar = scrollPane.getVerticalScrollBar();
        verticalScrollBar.setValue(verticalScrollBar.getMaximum());
        try
        {
            boolean isCMD=false;
            String s=textField.getText();
            if(s.length()==0)return;
            String[]t=s.split(":");
            if(t[0].charAt(0)=='['&&t[0].charAt(t[0].length()-1)==']')
            {
                if(t[0].equals("[logout]")&&t.length>1)
                {
                    boolean flag=true;
                    for(int i=0;i<t[1].length();++i)
                        if(t[1].charAt(i)>'9'||t[1].charAt(i)<'0'){flag=false;break;}
                    if(flag)
                    {
                        int qaq=Integer.parseInt(t[1]);
                        textArea.append(">>>\n");
                        textArea.append("command:"+s+"\n");
                        if(Users.containsKey(qaq))
                        {
                            textArea.append("succeed\n");
                            ClientHandler qwq=Users.get(Integer.parseInt(t[1]));
                            qwq.Send(new Message(MessageType.LOGOUT));
                        }
                        else
                        {
                            textArea.append("failed\n");
                        }
                        isCMD=true;textArea.append(">>>\n\n");
                        Thread.sleep(50);
                        JScrollBar qwq = scrollPane.getVerticalScrollBar();
                        qwq.setValue(verticalScrollBar.getMaximum());
                    }
                }
                if(t[0].equals("[announce]")&&t.length==3)
                {
                    int Id=Integer.parseInt(t[1]);
                    textArea.append(">>>\n");
                    textArea.append("command:"+s+"\n");
                    if(Users.containsKey(Id))
                    {
                        ClientHandler qwq=Users.get(Id);
                        qwq.writer.writeObject(new Message(MessageType.SYSTEM_ANNOUNCE,t[2]));
                        textArea.append("succeed\n");
                    }
                    else
                    {
                        textArea.append("failed\n");
                    }
                    isCMD=true;textArea.append(">>>\n\n");
                    Thread.sleep(50);
                    JScrollBar qwq = scrollPane.getVerticalScrollBar();
                    qwq.setValue(verticalScrollBar.getMaximum());
                }
            }
            if(!isCMD)
            {
                SendAll(new Message(s));

            }
            textField.setText("");
        }
        catch(Exception e1)
        {
            e1.printStackTrace();
        }
    }
    public void actionPerformed(ActionEvent e)
    {
        if(e.getActionCommand().equals("Send"))
        {
            sendMessage();
        }
        else
        {
            EnterToSend=!EnterToSend;
            if(EnterToSend)SendAnnounce.setText("Press [Enter] to Send");
            else SendAnnounce.setText("Press [Ctrl+Enter] to Send");
        }
    }
    //listen to keyevent [enter]/[ctrl+enter]
    public void keyPressed(KeyEvent e)
    {
        if(e.getKeyCode()==KeyEvent.VK_ENTER)
        {
            if((EnterToSend)==(e.getModifiersEx()==InputEvent.CTRL_DOWN_MASK))
            {
                textField.setText(textField.getText()+"↵");
            }
            else
            {
                sendMessage();
            }
        }
    }
    //print message to textArea
    public void printMessage(Message tmp) throws InterruptedException {
        String s=tmp.content;
        String[] t=s.split("↵");
        String res=new String("\n-------------------------------\n");
        res+=(String)("#");
        if(tmp.id==0) {res+="00000";} else {res+=tmp.id;}
        res+=(String)("-"+tmp.sender+" ");
        res+=(String)(dateFormat.format(tmp.sendTime) + "\n\n");
        for(int i=0;i<t.length;++i)res+=(String)(" - "+t[i]+"\n");
        textArea.append(res);
        Thread.sleep(20);
    }
    //send a message to all and add to history
    public synchronized void SendAll(Message tmp)throws Exception
    {
        long msgId=-1;
        try
        {
            msgId=historyDB.append(tmp);
        }
        catch(Exception e)
        {
            //a database problem must not stop the chat: keep broadcasting and log it
            textArea.append("[DB] failed to save message: "+e+"\n");
        }
        tmp.msgId=Math.max(msgId,0);
        tmp.type=MessageType.DELIVERY;
        History.add(tmp);
        printMessage(tmp);
        Vector<Integer> qwq=new Vector<Integer>();
        for(ClientHandler s:Users.values())
        {
            try
            {
                ObjectOutputStream ou=s.writer;
                ou.writeObject(tmp);ou.flush();
                qwq.add(s.userId);
            }
            catch(Exception e)
            {
                e.printStackTrace();
            }
        }
        if(webServer!=null)qwq.addAll(webServer.broadcast(tmp));
        Receiver.add(qwq);
        if(msgId>=0)
        {
            try
            {
                historyDB.addReceivers(msgId,qwq);
            }
            catch(Exception e)
            {
                textArea.append("[DB] failed to save receivers: "+e+"\n");
            }
        }

    }

    public boolean Cmp(String a,String b)
    //if Longest Common Subsequence LCS(a,b)>0.35*(|a|+|b|)
    // (for example LCS("abcd","ac")=2<=(0.35*6)=2.1) but LCS("abc","ac")=2>(0.35*5)=1.75;
            //then "ac" is keyword to "abc" but not "abcd"
    //or "b" is a substring of "a"
    //then I define b is a keyword of a
    //use dynamic programming to solve it
    {
        if(a.contains(b))return true;
        int n=a.length(),m=b.length();
        int[][] dp=new int[n+5][m+5];
        for(int i=1;i<=n;++i)
        {
            for(int j=1;j<=m;++j)
            {
                dp[i][j]=Math.max(dp[i-1][j],dp[i][j-1]);
                if((a.charAt(i-1)==b.charAt(j-1)))dp[i][j]=Math.max(dp[i][j],dp[i-1][j-1]+1);
            }
        }
        return 1.0*dp[n][m]>0.35*(n+m);
    }
    //allocate an unused user ID; used[] is shared by the TCP and the browser clients
    private synchronized int nextFreeId()
    {
        int id=(int)(Math.round(Math.random()*89999)+10000);
        while(used[id])id=(int)(Math.round(Math.random()*89999)+10000);
        used[id]=true;
        return id;
    }
    //LOGIN_SUCCEED carries the final number and nickname (they change when "#12345" is used)
    private static Message loginSucceed(int userId,String userName)
    {
        Message message=new Message(MessageType.LOGIN_SUCCEED,userName);
        message.id=userId;
        return message;
    }
    //---------------- ChatHub: what the browser client may do ----------------
    public void broadcastFromWeb(String content,int senderId,String senderName)throws Exception
    {
        SendAll(new Message(content,senderName,senderId));
    }
    public void broadcastSystem(String text)throws Exception
    {
        SendAll(new Message(text));
    }
    public java.util.List<Message> recentMessages(int limit)
    {
        java.util.List<Message> out=new ArrayList<Message>();
        int size=History.size();
        for(int i=Math.max(0,size-limit);i<size;++i)out.add(History.get(i));
        return out;
    }
    public java.util.List<Message> searchMessages(String keyword,String sender,int limit)
    {
        java.util.List<Message> out=new ArrayList<Message>();
        String kw=keyword==null?"":keyword.trim();
        String who=sender==null?"":sender.trim();
        if(kw.isEmpty()&&who.isEmpty())return out;
        for(int i=History.size()-1;i>=0&&out.size()<limit;--i)
        {
            Message m=History.get(i);
            if(!who.isEmpty()&&(m.sender==null||!m.sender.equals(who)))continue;
            if(!kw.isEmpty()&&(m.content==null||!Cmp(m.content,kw)))continue;
            out.add(m);
        }
        return out;
    }
    public java.util.List<ChatHub.OnlineUser> tcpOnlineUsers()
    {
        java.util.List<ChatHub.OnlineUser> out=new ArrayList<ChatHub.OnlineUser>();
        for(ClientHandler handler:Users.values())out.add(new ChatHub.OnlineUser(handler.userId,handler.userName));
        return out;
    }
    public synchronized int allocateUserId(String name)
    {
        int id=nextFreeId();
        activeIds.add(id);
        names[id]=name;
        logoutTime[id]=null;
        try
        {
            historyDB.recordLogin(id,name);
        }
        catch(Exception e)
        {
            textArea.append("[DB] failed to save login: "+e+"\n");
        }
        return id;
    }
    public synchronized ChatHub.ClaimResult claimUserId(int userId)
    {
        if(userId<10000||userId>99999)return new ChatHub.ClaimResult(ChatHub.ClaimResult.Status.NOT_FOUND,null);
        if(activeIds.contains(userId))return new ChatHub.ClaimResult(ChatHub.ClaimResult.Status.ONLINE,null);
        try
        {
            HistoryDB.UserRecord user=historyDB.findUser(userId);
            if(user==null||user.userName()==null||user.userName().isEmpty())
                return new ChatHub.ClaimResult(ChatHub.ClaimResult.Status.NOT_FOUND,null);
            activeIds.add(userId);
            used[userId]=true;
            names[userId]=user.userName();
            logoutTime[userId]=null;
            historyDB.recordLogin(userId,user.userName());
            return new ChatHub.ClaimResult(ChatHub.ClaimResult.Status.CLAIMED,user.userName());
        }
        catch(Exception e)
        {
            textArea.append("[DB] failed to claim #"+userId+": "+e+"\n");
            return new ChatHub.ClaimResult(ChatHub.ClaimResult.Status.ERROR,null);
        }
    }
    public void releaseUserId(int userId)
    {
        activeIds.remove(userId);
    }
    public void recordUserLogout(int userId)
    {
        Date now=new Date();
        logoutTime[userId]=now;
        try
        {
            historyDB.recordLogout(userId,now);
        }
        catch(Exception e)
        {
            textArea.append("[DB] failed to save logout: "+e+"\n");
        }
    }
    class ClientHandler implements Runnable//threads
    {
        private final Socket socket;
        private final ObjectInputStream reader;
        private final ObjectOutputStream writer;
        private int userId;
        private String userName;
        public ClientHandler(Socket socket) throws IOException {
            this.socket = socket;
            this.writer=new ObjectOutputStream(socket.getOutputStream());
            this.reader=new ObjectInputStream(socket.getInputStream());
            this.userId=nextFreeId();
            Send(new Message(MessageType.SYSTEM_ANNOUNCE,(String)("Your ID is #"+userId)));
        }
        //continue to listen to the client
        public void run(){
            textArea.append("Client " + socket.getInetAddress()+" link\n");
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            JScrollBar verticalScrollBar = scrollPane.getVerticalScrollBar();
            verticalScrollBar.setValue(verticalScrollBar.getMaximum());
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            JScrollBar qaq = scrollPane.getVerticalScrollBar();
            qaq.setValue(verticalScrollBar.getMaximum());
            //Set some hints
            //listen to the Cilent
            try
            {
                Message tmp=(Message)(reader.readObject());
                boolean flag=true;
                while(flag&&tmp!=null)
                {
                    switch(tmp.type)
                    {
                        case MessageType.REQUEST_ALL_HISTORY :// request history
                        {
                            Send(new Message(MessageType.START_DELIVERY));
                            for(Message s:History)Send(s);
                            Send(new Message(MessageType.END_DELIVERY));
                            break;
                        }
                        case MessageType.LOGIN_REQUEST:// request login
                        {
                            String requested=tmp.content==null?"":tmp.content.trim();
                            if(this.userName!=null)
                            {
                                Send(new Message(MessageType.LOGIN_FAILED,"You are already logged in."));
                                break;
                            }
                            //"#12345" logs in again with a remembered number
                            if(requested.startsWith("#"))
                            {
                                Integer desired=ChatHub.parseUserId(requested.substring(1));
                                if(desired==null)
                                {
                                    Send(new Message(MessageType.LOGIN_FAILED,"The number must look like #10000 ... #99999."));
                                    break;
                                }
                                ChatHub.ClaimResult claim=claimUserId(desired);
                                if(claim.status()!=ChatHub.ClaimResult.Status.CLAIMED)
                                {
                                    String reason=switch(claim.status())
                                    {
                                        case ONLINE -> "That number is already online. Try again later.";
                                        case NOT_FOUND -> "No account uses #"+desired+". Check the number and try again.";
                                        default -> "That account cannot be loaded right now.";
                                    };
                                    Send(new Message(MessageType.LOGIN_FAILED,reason));
                                    break;
                                }
                                int oldId=this.userId;
                                this.userId=desired;
                                this.userName=claim.name();
                                used[desired]=true;
                                names[desired]=claim.name();
                                if(oldId!=desired)used[oldId]=false;//free the provisional number
                                Send(loginSucceed(desired,userName));
                                SendAll(new Message((String)("#"+desired+"-"+userName+" enters... Welcome ~")));
                                Users.put(desired,this);
                                if(webServer!=null)webServer.broadcastPresence();
                                break;
                            }
                            if(requested.isEmpty())
                            {
                                Send(new Message(MessageType.LOGIN_FAILED,"The nickname cannot be empty."));
                                break;
                            }
                            this.userName=requested;
                            int qwq=this.userId;
                            used[qwq]=true;names[qwq]=this.userName;logoutTime[qwq]=null;
                            activeIds.add(qwq);
                            try
                            {
                                historyDB.recordLogin(qwq,this.userName);
                            }
                            catch(Exception e)
                            {
                                textArea.append("[DB] failed to save login: "+e+"\n");
                            }
                            Send(loginSucceed(qwq,this.userName));                            SendAll(new Message((String)("#"+userId+"-"+userName+" enters... Welcome ~")));
                            Users.put(qwq,this);
                            if(webServer!=null)webServer.broadcastPresence();
                            break;
                        }
                        case MessageType.COMMON:// receive a message
                        {
                            SendAll(tmp);
                            break;
                        }
                        case MessageType.REQUEST_ONLINE_USER_LIST:// request online user
                        {
                            Send(new Message(MessageType.ADDITION,"-------------------\nNow you can chat with ......\n\n"));
                            Send(new Message(MessageType.START_DELIVERY));
                            for(ClientHandler s:Users.values())
                            {
                                Send(new Message(MessageType.USER,s.userName,s.userId,null));
                            }
                            if(webServer!=null)for(ChatHub.OnlineUser user:webServer.webOnlineUsers())
                            {
                                Send(new Message(MessageType.USER,user.name(),user.id(),null));
                            }
                            Send(new Message(MessageType.END_DELIVERY));
                            break;
                        }
                        case MessageType.LAST_RECEIVER://search receiver
                        {
                            Send(new Message(MessageType.START_DELIVERY));
                            boolean ff=false;
                            for(int i=History.size()-1;i>=0;--i)
                            {
                                Message cur=History.get(i);
                                if(cur.id==userId)
                                {
                                    Send(new Message(MessageType.ADDITION,"^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^"));
                                    Send(cur);Vector<Integer> v=Receiver.get(i);
                                    if(v.size()==1)
                                    {
                                        Send(new Message(MessageType.ADDITION,"******\n"));
                                        Send(new Message(MessageType.ADDITION,"Only the server received\n"));
                                        Send(new Message(MessageType.ADDITION,"******\n\n"));
                                    }
                                    else for(Integer j:v)if(j!=cur.id)
                                    {
                                        if(Users.containsKey(j))
                                        {
                                            Send(new Message(MessageType.USER,names[j],j,null));
                                        }
                                        else
                                        {
                                            Send(new Message(MessageType.USER,names[j],j,logoutTime[j]));
                                        }
                                    }
                                    Send(new Message(MessageType.ADDITION,"\n\n"));
                                    ff=true;
                                }
                            }
                            if(!ff)Send(new Message(MessageType.ADDITION,"Nothing found! \n\n"));
                            Send(new Message(MessageType.END_DELIVERY));
                            break;
                        }
                        case MessageType.SEARCH_RECEIVER://search receiver by content
                        {
                            Send(new Message(MessageType.START_DELIVERY));
                            boolean ff=false;
                            for(int i=History.size()-1;i>=0;--i)
                            {
                                Message cur=History.get(i);
                                String qwq=cur.content;
                                if(qwq.equals(tmp.content))
                                {
                                    Send(new Message(MessageType.ADDITION,"^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^"));
                                    Send(cur);Vector<Integer> v=Receiver.get(i);
                                    if(v.size()==1)
                                    {
                                        Send(new Message(MessageType.ADDITION,"******\n"));
                                        Send(new Message(MessageType.ADDITION,"Only the server received\n"));
                                        Send(new Message(MessageType.ADDITION,"******\n\n"));
                                    }
                                    else for(Integer j:v)if(j!=cur.id)
                                    {
                                        if(Users.containsKey(j))
                                        {
                                            Send(new Message(MessageType.USER,names[j],j,null));
                                        }
                                        else
                                        {
                                            Send(new Message(MessageType.USER,names[j],j,logoutTime[j]));
                                        }
                                    }
                                    Send(new Message(MessageType.ADDITION,"\n\n"));
                                    ff=true;
                                }
                            }
                            if(!ff)Send(new Message(MessageType.ADDITION,"Nothing found! \n\n"));
                            Send(new Message(MessageType.END_DELIVERY));
                            break;
                        }
                        case MessageType.SEARCH_BY_USERNAME://search message by username
                        {
                            Send(new Message(MessageType.START_DELIVERY));
                            boolean ff=false;
                            for(int i=History.size()-1;i>=0;--i)
                            {
                                Message cur=History.get(i);
                                String qwq=cur.sender;
                                if(qwq.equals(tmp.content))
                                {
                                    Send(new Message(MessageType.ADDITION,"^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^"));
                                    Send(cur);Send(new Message(MessageType.ADDITION,"\n\n"));ff=true;
                                }
                            }
                            if(!ff)Send(new Message(MessageType.ADDITION,"Nothing found! \n\n"));
                            Send(new Message(MessageType.END_DELIVERY));
                            break;
                        }
                        case MessageType.SEARCH_BY_KEYWORD://search message by keyword
                        {
                            Send(new Message(MessageType.START_DELIVERY));
                            boolean ff=false;
                            for(int i=History.size()-1;i>=0;--i)
                            {
                                Message cur=History.get(i);
                                if(cur==null)continue;
                                String qwq=cur.content;
                                if(Cmp(qwq,tmp.content))
                                {
                                    Send(new Message(MessageType.ADDITION,"^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^"));
                                    Send(cur);Send(new Message(MessageType.ADDITION,"\n\n"));ff=true;
                                }
                            }
                            if(!ff)Send(new Message(MessageType.ADDITION,"Nothing found! \n\n"));
                            Send(new Message(MessageType.END_DELIVERY));
                            break;
                        }
                    }
                    tmp=(Message)(reader.readObject());
                    System.out.println("get "+tmp.content+"("+tmp.type+")");
                }
            }
            catch(Exception e)
            {
                System.out.println("#"+userId+"-"+userName+" exits...");
//                e.printStackTrace();
            }finally
            {
                try {
                    Users.remove(userId,this);
                    if(webServer!=null)webServer.broadcastPresence();
                    logoutTime[userId]=new Date();
                    if(historyDB!=null&&userName!=null)
                    {
                        try
                        {
                            historyDB.recordLogout(userId,logoutTime[userId]);
                        }
                        catch(Exception e)
                        {
                            textArea.append("[DB] failed to save logout: "+e+"\n");
                        }
                    }
                    if(userName!=null)releaseUserId(userId);
                    else used[userId]=false;//connection closed before login
                    try
                    {
                        SendAll(new Message((String)("#"+userId+"-"+userName+" exits... Farewell ~")));
                    }
                    catch(Exception e)
                    {
                        e.printStackTrace();
                    }
                    socket.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
        public void Send(Message tmp)//Send a Message type variable
        {
            try
            {
                writer.writeObject(tmp);
                writer.flush();
                Thread.sleep(1);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }
}
