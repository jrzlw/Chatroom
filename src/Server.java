import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;


public class Server extends JFrame implements KeyListener, ActionListener {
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
    FOUT fout;//a file class FOUT.You can check in FOUT.java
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
        this.setVisible(true);
        button.addActionListener(this);
        textField.addKeyListener(this);
        switchButton.addActionListener(this);
        //Setting UI, and add Listeners
        try
        {

            ServerSocket serverSocket =new ServerSocket(1009);
            textArea.append("Server Start\n");
            //get history message from history.txt
            File location = new File(Server.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File historyFile = new File(location.isFile() ? location.getParentFile() : new File("."), "History.txt");
            FIN fin=new FIN(historyFile.getPath());
            Message h=fin.Read();
            while(h!=null)
            {
                History.add(h);
                Receiver.add(new Vector<Integer>());
                printMessage(h);h.type=MessageType.DELIVERY;
                h=fin.Read();
            }
            fin.Close();
            fout=new FOUT(historyFile.getPath());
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
    public void SendAll(Message tmp)throws Exception
    {
        fout.Write(tmp);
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
        Receiver.add(qwq);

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
            int qwq=(int)(Math.round(Math.random()*89999)+10000);
            while(used[qwq])qwq=(int)(Math.round(Math.random()*89999)+10000);
            this.userId=qwq;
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
                            this.userName=tmp.content;
                            int qwq=this.userId;used[qwq]=true;names[qwq]=this.userName;
                            Send(new Message(MessageType.LOGIN_SUCCEED,qwq));
                            SendAll(new Message((String)("#"+userId+"-"+userName+" enters... Welcome ~")));
                            Users.put(qwq,this);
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
                    logoutTime[userId]=new Date();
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
