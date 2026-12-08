import javax.swing.*;
import java.awt.*;
import java.awt.desktop.ScreenSleepEvent;
import java.awt.event.*;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;

public class Client extends JFrame implements ActionListener, KeyListener {
    public static void main(String args[]) {new Client();}
    public void keyTyped(KeyEvent e){}
    public void keyReleased(KeyEvent e){}
    private JTextArea textArea;
    private JFrame frame;
    private JPanel panel;
    private JScrollPane scrollPane;
    private JButton button;
    private JTextField textField;
    SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    private boolean WaitForLink;
    ObjectInputStream reader;
    ObjectOutputStream writer;
    private JButton switchButton;
    private boolean EnterToSend=false;
    private JTextField SendAnnounce;
    private JTextField Title;
    private int channel;
    private boolean channelOpen;
    private int userId;
    private String userName;
    public boolean tryLogin;
    public boolean hasSent;
    private JTextArea sAnnounce;
    private JScrollPane SP;
    private JButton Group;
    private JButton Search;
    private JButton Command;
    private Socket socket;
    public Client()
    {
        textArea = new JTextArea();
        textArea.setEditable(false);
        textArea.setFont(new Font("Terminal", Font.PLAIN, 16));
        tryLogin=true;hasSent=false;

        sAnnounce=new JTextArea();
        sAnnounce.setSize(160,100);
        sAnnounce.setText("From Admin:\n------\nHi Hi ~ QwQ\n\n");
        sAnnounce.setEditable(false);
        sAnnounce.setLineWrap(true);        //激活自动换行功能
        sAnnounce.setWrapStyleWord(true);

        sAnnounce.setFont(new Font("Terminal", Font.PLAIN, 14));
        SP=new JScrollPane(sAnnounce);
        scrollPane = new JScrollPane(textArea);

        panel = new JPanel();
        Title=new JTextField(15);
        Title.setFont(new Font("Terminal", Font.PLAIN, 28));
        Title.setEditable(false);
        Title.setText("Link to Server");
        Title.setHorizontalAlignment(SwingConstants.CENTER);

        textField = new JTextField(20);
        SendAnnounce = new JTextField(20);
        SendAnnounce.setEditable(false);
        SendAnnounce.setText("Press [Enter] to Send");
        button= new JButton("Send");
        Group=new JButton("Group");
        Search=new JButton("Search");
        Command=new JButton("Cmd");
        switchButton = new JButton("↹");
        panel.add(SendAnnounce);
        panel.add(textField);
        panel.add(button);
        panel.add(switchButton);
        panel.add(Group);
        panel.add(Search);
        panel.add(Command);
        EnterToSend=true;
        this.add(Title,BorderLayout.NORTH);
        this.add(scrollPane, BorderLayout.CENTER);
        this.add(panel, BorderLayout.SOUTH);
        this.add(SP,BorderLayout.WEST);
        this.setTitle("ChatRoom Client");
        this.setSize(800,500);
        this.setLocation(1000,500);
        this.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        this.setVisible(true);
        //UI Setting
        channel=0;
        channelOpen=false;
        button.addActionListener(this);
        textField.addKeyListener(this);
        switchButton.addActionListener(this);
        Group.addActionListener(this);
        Search.addActionListener(this);
        Command.addActionListener(this);
        textField.setText("127.0.0.1:1009");
        WaitForLink=true;
        textArea.setText("\n>>>\n\nPlease enter the server's address: \n\n\n");
        //Try to link a server
        while(WaitForLink)
        {
            try
            {
                Thread.sleep(200);
            }
            catch (InterruptedException e)
            {
                throw new RuntimeException(e);
            }
        }
        //link succeed
        Title.setText("Welcome QwQ~");
        try
        {
            Thread.sleep(1800);
        }
        catch (InterruptedException e)
        {
            throw new RuntimeException(e);
        }
        //try to login
        Title.setText("Login");
        try
        {
            Message tmp=(Message)(reader.readObject());
            textArea.setText("\n>>>\n\nPlease Input Your UserName\n(or type #12345 to get an old account):\n\n");
            boolean loop=true;
            // continue to listen to the server until (forced) logout
            while(tmp!=null&&loop)
            {
                switch(tmp.type)
                {
                    case MessageType.COMMON:
                    {
                        if(channelOpen)
                        {
                            printMessage(tmp);//if channel is open, print out current message
                        }
                        break;
                    }
                    case MessageType.DELIVERY:
                    {
                        printMessage(tmp);//when doing delivery, print out all message from server
                        break;
                    }
                    case MessageType.START_DELIVERY:
                    {
                        channelOpen=false;
                        break;
                    }
                    case MessageType.END_DELIVERY:
                    {
                        //delivery ends, channel reopen
                        if(channel==ChannelType.GROUP_CHAT)channelOpen=true;
                        break;
                    }
                    case MessageType.LOGOUT:
                    {
                        System.out.println("You're kicked by admin");//is forced to Logout
                        loop=false;System.exit(0);
                        break;
                    }
                    case MessageType.CLEAR:
                    {
                        textArea.setText("");//clear the textArea
                        break;
                    }
                    case MessageType.LOGIN_SUCCEED:
                    {

                        userId=tmp.id;//assign ID from server
                        if(tmp.content!=null&&!tmp.content.isEmpty())userName=tmp.content;//server may return the stored nickname
                        tryLogin=false;//login
                        textArea.setText("\n>>>\n\nWelcome "+userName+" !!!\n\n>>>\n\n");
                        textArea.append("Your number is #"+userId+".\n");
                        textArea.append("Remember it: next time log in with #"+userId+".\n\n");
                        textArea.append("Click [Group] to chat !! -> \n\n");
                        Title.setText("Welcome QwQ!~");
                        Send(new Message(MessageType.REQUEST_ONLINE_USER_LIST));
                        channel=ChannelType.ONLINE_USER_LIST;//ask for history message
                        break;
                    }
                    case MessageType.LOGIN_FAILED:
                    {
                        //the server rejected the nickname or the number: allow another try
                        tryLogin=true;
                        hasSent=false;
                        textArea.append(">>>\n\n"+tmp.content);
                        textArea.append("\n\nPlease enter your nickname or #number:\n\n");
                        textField.setText("");
                        break;
                    }
                    case MessageType.SYSTEM_ANNOUNCE://receive a system announce
                    {
                        sAnnounce.append("------\n");
                        sAnnounce.append(tmp.content);
                        sAnnounce.append("\n\n");
                        JScrollBar verticalScrollBar = SP.getVerticalScrollBar();
                        verticalScrollBar.setValue(verticalScrollBar.getMaximum());
                        break;
                    }
                    case MessageType.USER://receive a user's info
                    {
                        textArea.append("******\nUser: #"+tmp.id+"-"+tmp.content+"\n");
                        if(tmp.sendTime!=null) {textArea.append("Logout Time:"+tmp.sendTime+"\n");}
                        else {textArea.append("Online\n");}textArea.append("******\n\n");
                        break;
                    }
                    case MessageType.ADDITION://just print something
                    {
                        textArea.append(tmp.content);
                        break;
                    }
                }
                tmp=(Message)(reader.readObject());
                System.out.println("get "+tmp.content+"("+tmp.type+")");//debug
            }
            socket.close();
        }catch(Exception e)
        {
            System.out.println("Server Not Found");
//            System.exit(1);
            e.printStackTrace();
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
//        res+=(String)(tmp.type + "\n");
        for(int i=0;i<t.length;++i)res+=(String)(" - "+t[i]+"\n");
        textArea.append(res);
        Thread.sleep(50);
        JScrollBar verticalScrollBar = scrollPane.getVerticalScrollBar();
        verticalScrollBar.setValue(verticalScrollBar.getMaximum());
    }
    //Send a message to server
    public void Send(Message tmp)//Send a Message class to server
    {
        try
        {
            writer.writeObject(tmp);
            writer.flush();
            Thread.sleep(1);
        }
        catch(Exception e)
        {
            e.printStackTrace();
        }
    }
    //send message/command from input space
    public void sendMessage() throws InterruptedException//send a message from textField
    {
        if(WaitForLink)
        {
            String s=textField.getText();
            try {
                String[] t=s.split(":");
                socket = new Socket(t[0], Integer.parseInt(t[1]));
                writer = new ObjectOutputStream(socket.getOutputStream());
                reader = new ObjectInputStream(socket.getInputStream());
                WaitForLink=false;
                textArea.setText("\n>>>\n\nSuccessfully link to server ["+s+"]...\n\n");
                textField.setText("");
                Title.setText("Login");
            }
            catch(Exception e)
            {
                textArea.append("[Error] Server ["+s+"] Not Fount\n\n");
            }
            return;
        }
        String s=textField.getText();
        if(s.length()==0)return;
        if(tryLogin)//try to login , send the username to server
        {
            if(hasSent)return;//ban resend
            userName=s;Send(new Message(MessageType.LOGIN_REQUEST,userName));
            textField.setText("");hasSent=true;
        }
        else//send common message
        {
            String[] t=s.split(":");
            if(t.length==0)return;
            boolean isCMD=false;
            if(t[0].charAt(0)=='['&&t[0].charAt(t[0].length()-1)==']')
            {
                if(t.length>1&&t[0].equals("[print-receiver]"))
                {

                    channel=ChannelType.LAST_MESSAGE;
                    textArea.setText("");
                    Title.setText("Messages and its Receivers");
                    String t1=t[1];for(int j=2;j<t.length;++j)t1+=t[j]+":";
                    if(t1.equals("the-message"))
                    {
                        textArea.append(">>>\nCommand:[print-receiver]:the-message\n>>>\n\n");
                        Send(new Message(MessageType.LAST_RECEIVER));
                    }
                    else
                    {
                        textArea.append(">>>\nCommand:[print-receiver]:"+t1+"\n>>>\n\n");
                        Send(new Message(MessageType.SEARCH_RECEIVER,t1));
                    }
                    isCMD=true;
                }
                if(t.length>1&&t[0].equals("[search-by-username]"))
                {
                    channel=ChannelType.LAST_MESSAGE;
                    textArea.setText("");
                    Title.setText("Search Results");
                    String t1=t[1];for(int j=2;j<t.length;++j)t1+=t[j]+":";
                    textArea.append(">>>\n"+s+"\n>>>\n\n");
                    Send(new Message(MessageType.SEARCH_BY_USERNAME,t1));isCMD=true;
                }
                if(t.length>1&&t[0].equals("[search-by-keyword]"))
                {
                    channel=ChannelType.LAST_MESSAGE;
                    textArea.setText("");
                    Title.setText("Search Results");
                    String t1=t[1];for(int j=2;j<t.length;++j)t1+=t[j]+":";
                    textArea.append(">>>\n"+s+"\n>>>\n\n");
                    Send(new Message(MessageType.SEARCH_BY_KEYWORD,t1));isCMD=true;
                }
                if(t[0].equals("[online-users]"))
                {
                    channel=ChannelType.ONLINE_USER_LIST;
                    textArea.setText("");
                    Title.setText("Online Users");
                    textArea.append(">>>\n"+s+"\n>>>\n\n");
                    Send(new Message(MessageType.REQUEST_ONLINE_USER_LIST));isCMD=true;
                }
            }
            if(!isCMD)
            {
                Send(new Message(s,userName,userId));
            }
            textField.setText("");
        }
    }
    // listen to button's action
    public void actionPerformed(ActionEvent e)
    {
        if(e.getActionCommand().equals("Send"))//[Send] is clicked
        {
            if(channel!=0)return;//if user is not checking with group then break
            try {
                sendMessage();
            } catch (InterruptedException ex) {
                throw new RuntimeException(ex);
            }
        }
        else if(e.getActionCommand().equals("Group"))
        {
            if(tryLogin)return;
            channel=ChannelType.GROUP_CHAT;
            Title.setText(userName+"'s ChatRoom");
            channelOpen=false;
            textArea.setText("");
            Send(new Message(MessageType.REQUEST_ALL_HISTORY));
        }
        else if(e.getActionCommand().equals("Search"))
        {
            textField.setText("[search-by-keyword]:"+textField.getText());
            try {
                sendMessage();
            } catch (InterruptedException ex) {
                throw new RuntimeException(ex);
            }
        }
        else if(e.getActionCommand().equals("Cmd"))
        {
            textField.setText("[command]:"+textField.getText());
        }
        else// [↹] is clicked
        {
            EnterToSend=!EnterToSend;
            if(EnterToSend)SendAnnounce.setText("Press [Enter] to Send");
            else SendAnnounce.setText("Press [Ctrl+Enter] to Send");
        }
    }
    //listen to key press [Enter] or [Ctrl+Enter]
    public void keyPressed(KeyEvent e)
    {
        if(channel!=0)return;//if user is not checking with group then break
        if(e.getKeyCode()==KeyEvent.VK_ENTER)//Judge [send] or [newLine]
        {
            if((EnterToSend)==(e.getModifiersEx()== InputEvent.CTRL_DOWN_MASK))
            {
                textField.setText(textField.getText()+"↵");
            }
            else
            {
                try {
                    sendMessage();
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
            }
        }
    }
}
